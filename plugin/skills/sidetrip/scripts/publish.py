#!/usr/bin/env python3
"""Publish an APK in a Sidetrip store, a private GitHub repository read by the Sidetrip app.

    python3 publish.py --store owner/apk-store --apk app-debug.apk \\
        --summary "collision corrigée" \\
        --change "La balle ne traverse plus la raquette" --change "Le son suit chaque rebond" \\
        --check "Finir deux niveaux sans perdre de balle" \\
        --fixes 12 --source owner/rebond --commit a41f9c2

--store takes owner/name, an address or the path of a clone. The APK is signed again with the store's own test key, so that
every version installs over the previous one whatever machine built it. Nothing is written in the
working tree of the clone: the new commit is made aside, then pushed.

Only the Python standard library is needed, plus git and a JDK. Android's build tools are looked
for on the machine, and downloaded once if they are missing. An APK over 100 MB, which git cannot
hold, goes in a GitHub release of the store: that takes the gh command, or a token in GH_TOKEN.
"""
import argparse
import datetime
import hashlib
import json
import os
import platform
import re
import secrets
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import zipfile
from pathlib import Path

import reports

MAX_APK = 100 * 1000 * 1000  # GitHub refuses larger files in git
MAX_ASSET = 2 * 1000 * 1000 * 1000  # and larger ones in a release
WARN_APK = 50 * 1000 * 1000
KEY = "signing/test.properties"
CACHE = Path(os.environ.get("XDG_CACHE_HOME", Path.home() / ".cache")) / "sidetrip"
TOOLS_URL = "https://dl.google.com/android/repository/build-tools_r35_{}.zip"
TOOLS = ("aapt2", "apksigner", "zipalign")
SDKS = ("~/Android/Sdk", "~/AppData/Local/Android/Sdk", "~/Library/Android/sdk", "/opt/android-sdk", "/usr/lib/android-sdk")


class Stop(Exception):
    """Something the caller has to fix, told in one sentence."""


def run(*command, data=None, env=None, check=True):
    done = subprocess.run([str(c) for c in command], input=data, capture_output=True, env={**os.environ, **(env or {})})
    if check and done.returncode:
        raise Stop(f"{Path(str(command[0])).name} a échoué : {(done.stderr or done.stdout).decode(errors='replace').strip()[-600:]}")
    return done


def text(*command, **kwargs):
    """What it printed, with the same ends of lines on every system."""
    return run(*command, **kwargs).stdout.decode(errors="replace").replace("\r\n", "\n")


# --- Android's tools -------------------------------------------------------------------------


def tools_in(folder):
    """name -> file, or None when one is missing. On Windows they are aapt2.exe, zipalign.exe and apksigner.bat."""
    found = {name: next((f for end in ("", ".exe", ".bat") if (f := folder / (name + end)).is_file()), None) for name in TOOLS}
    return found if all(found.values()) else None


def find_tools():
    folders = []
    for root in (os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT"), *SDKS):
        if root:
            folders += [f for f in Path(root).expanduser().glob("build-tools/*") if tools_in(f)]
    if folders:
        return tools_in(max(folders, key=lambda f: [int(n) for n in re.findall(r"\d+", f.name)]))
    kept = CACHE / "build-tools"
    if not kept.exists():
        system = {"Linux": "linux", "Darwin": "macosx", "Windows": "windows"}[platform.system()]
        print("Téléchargement des outils Android (une seule fois)…", file=sys.stderr)
        CACHE.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=CACHE) as temp:
            archive = Path(temp) / "tools.zip"
            urllib.request.urlretrieve(TOOLS_URL.format(system), archive)
            with zipfile.ZipFile(archive) as z:
                z.extractall(temp)
            folder = next(Path(temp).glob("android-*"))
            for name in TOOLS:
                for tool in folder.glob(name + "*"):
                    tool.chmod(0o755)
            folder.rename(kept)
    return tools_in(kept)


class Apk:
    def __init__(self, path, tools):
        self.path, self.tools = Path(path), tools
        if not self.path.is_file():
            raise Stop(f"APK introuvable : {path}")
        self.badging = text(tools["aapt2"], "dump", "badging", self.path)
        package = re.search(r"package: name='([^']+)' versionCode='(\d*)' versionName='([^']*)'", self.badging)
        if not package:
            raise Stop("Ce fichier n'est pas un APK lisible.")
        self.id, self.code, self.version = package[1], int(package[2] or 0), package[3]
        low = re.search(r"(?:minSdkVersion|sdkVersion):'(\d+)'", self.badging)
        self.min_sdk = int(low[1]) if low else 1
        self._resources = None

    @property
    def label(self):
        for key in ("application-label-fr", "application-label"):
            if found := re.search(rf"^{key}:'(.*)'$", self.badging, re.M):
                return found[1].replace("\\'", "'")
        return self.id

    def certificate(self):
        out = run(self.tools["apksigner"], "verify", "--print-certs", self.path, check=False).stdout.decode(errors="replace")
        found = re.search(r"certificate SHA-256 digest: ([0-9a-f]{64})", out)
        return found[1] if found else None

    # The icon: a picture when there is one, otherwise the adaptive icon drawn from its vectors.

    def resources(self):
        """id -> (name, [(configuration, value)])"""
        if self._resources is None:
            self._resources, current = {}, None
            for line in text(self.tools["aapt2"], "dump", "resources", self.path).splitlines():
                if found := re.match(r"\s*resource (0x[0-9a-f]+) (\S+)", line):
                    current = (found[2], [])
                    self._resources[found[1]] = current
                elif current and (found := re.match(r"\s*\((.*?)\) (?:\(file\) )?(\S+)", line)):
                    current[1].append((found[1], found[2]))
        return self._resources

    def icon(self):
        paths = [(int(d), p) for d, p in re.findall(r"^application-icon-(\d+):'([^']+)'", self.badging, re.M)]
        paths = [(d if d < 60000 else 0, p) for d, p in paths]
        candidates = {p for _, p in paths}
        for _, values in self.resources().values():
            files = [v for _, v in values]
            if candidates & set(files):
                candidates |= set(files)
        with zipfile.ZipFile(self.path) as z:
            pictures = [z.read(p) for p in candidates if p.endswith((".png", ".webp")) and p in z.namelist()]
        if pictures:
            return max(pictures, key=len)
        for path in candidates:
            if path.endswith(".xml"):
                try:
                    return self.draw_adaptive(path)
                except Exception as error:  # an unusual icon must not stop a release
                    print(f"Icône vectorielle non dessinée ({error}).", file=sys.stderr)
        return None

    def xml(self, path):
        """Nested (tag, attributes, children), from aapt2's own dump."""
        root = ("", {}, [])
        stack = [(-1, root)]
        for line in text(self.tools["aapt2"], "dump", "xmltree", "--file", path, self.path).splitlines():
            depth = len(line) - len(line.lstrip())
            if found := re.match(r"\s*E: (\S+)", line):
                node = (found[1], {}, [])
                while stack[-1][0] >= depth:
                    stack.pop()
                stack[-1][1][2].append(node)
                stack.append((depth, node))
            elif found := re.match(r"\s*A: (?:\S*:)?(\w+)(?:\(0x[0-9a-f]+\))?=(.*)$", line):
                value = found[2].split(" (Raw:")[0].strip()
                stack[-1][1][1][found[1]] = value.strip('"')
        return root[2][0]

    def resolve(self, value):
        """Follows @0x7f… references down to a colour or a file."""
        for _ in range(8):
            found = re.match(r"@?(0x[0-9a-f]{8})$", value or "")
            if not found or found[1] not in self.resources():
                return value
            values = self.resources()[found[1]][1]
            value = max(values, key=lambda v: ("anydpi" in v[0], "nodpi" in v[0], "xxxhdpi" in v[0], v[0] == ""))[1]
        return value

    def draw_adaptive(self, path):
        import base64

        cairosvg = need("cairosvg")
        node = self.xml(path)
        layers = {tag: attributes for tag, attributes, _ in node[2]} if node[0] == "adaptive-icon" else {}
        parts = []
        for name in ("background", "foreground") if layers else ("",):
            value = self.resolve(layers[name]["drawable"]) if layers else path
            if value.startswith("#"):
                color, alpha = colour(value)
                parts.append(f'<rect width="108" height="108" fill="{color}" fill-opacity="{alpha}"/>')
            elif value.endswith((".png", ".webp")):
                with zipfile.ZipFile(self.path) as z:
                    data = base64.b64encode(z.read(value)).decode()
                kind = "png" if value.endswith(".png") else "webp"
                parts.append(f'<image width="108" height="108" href="data:image/{kind};base64,{data}"/>')
            else:
                parts.append(self.vector(self.xml(value)))
        # Launchers only show the middle of the 108 units.
        box = "18 18 72 72" if layers else "0 0 108 108"
        svg = f'<svg xmlns="http://www.w3.org/2000/svg" width="192" height="192" viewBox="{box}">{"".join(parts)}</svg>'
        return cairosvg.svg2png(bytestring=svg.encode(), output_width=192, output_height=192)

    def vector(self, node):
        tag, attributes, children = node
        if tag != "vector":
            raise ValueError(f"{tag} n'est pas un dessin vectoriel")
        width, height = float(attributes["viewportWidth"]), float(attributes["viewportHeight"])
        inner = "".join(self.shape(child) for child in children)
        return f'<svg width="108" height="108" viewBox="0 0 {width} {height}">{inner}</svg>'

    def shape(self, node):
        tag, a, children = node
        number = lambda key, default=0.0: float(a.get(key, default))
        if tag == "group":
            px, py = number("pivotX"), number("pivotY")
            moves = f"translate({number('translateX') + px} {number('translateY') + py}) rotate({number('rotation')}) scale({number('scaleX', 1)} {number('scaleY', 1)}) translate({-px} {-py})"
            return f'<g transform="{moves}">{"".join(self.shape(child) for child in children)}</g>'
        if tag != "path":
            return ""
        style = []
        for part, alpha_key in (("fill", "fillAlpha"), ("stroke", "strokeAlpha")):
            value = self.resolve(a.get(part + "Color"))
            if value and value.endswith(".xml"):  # a gradient: its first colour is close enough here
                value = re.search(r"#[0-9a-f]{6,8}", json.dumps(self.xml(value))).group(0)
            color, alpha = colour(value) if value and value.startswith("#") else ("none", 1)
            style.append(f'{part}="{color}" {part}-opacity="{alpha * number(alpha_key, 1)}"')
        caps, joins = ("butt", "round", "square"), ("miter", "round", "bevel")
        pick = lambda key, names: names[int(a.get(key, "0"))] if a.get(key, "0").isdigit() else a[key]
        style.append(f'stroke-width="{number("strokeWidth")}" stroke-linecap="{pick("strokeLineCap", caps)}" stroke-linejoin="{pick("strokeLineJoin", joins)}"')
        rule = ' fill-rule="evenodd"' if a.get("fillType") in ("1", "evenOdd") else ""
        return f'<path d="{a["pathData"]}" {" ".join(style)}{rule}/>'


def colour(value):
    """#aarrggbb -> ("#rrggbb", opacity)"""
    digits = value.lstrip("#")
    if len(digits) in (3, 4):
        digits = "".join(c * 2 for c in digits)
    alpha = int(digits[:2], 16) / 255 if len(digits) == 8 else 1
    return "#" + digits[-6:], round(alpha, 3)


def need(module):
    try:
        return __import__(module)
    except ImportError:
        for extra in ([], ["--break-system-packages"]):
            if not run(sys.executable, "-m", "pip", "install", "-q", *extra, module, check=False).returncode:
                return __import__(module)
        raise


# --- The store -------------------------------------------------------------------------------


class Store:
    """The repository, handled through git's plumbing: no checkout, so old APKs are not downloaded."""

    def __init__(self, where, folder):
        self.index = {"GIT_INDEX_FILE": str(Path(folder) / "index")}
        if re.fullmatch(r"[\w.-]+/[\w.-]+", where) and not Path(where).exists():
            where = f"https://github.com/{where}.git"
        self.dir = self.clone_at(where)
        if not self.dir:
            self.dir = str(Path(folder) / "store.git")
            light = run("git", "clone", "-q", "--bare", "--depth", "1", "--filter=blob:none", where, self.dir, check=False)
            if light.returncode:
                shutil.rmtree(self.dir, ignore_errors=True)
                run("git", "clone", "-q", "--bare", "--depth", "1", where, self.dir)
        self.remote = text("git", "--git-dir", self.dir, "remote").split()[0]
        address = text("git", "--git-dir", self.dir, "remote", "get-url", self.remote).strip()
        self.name = "/".join(re.split(r"[/:]", address.removesuffix(".git"))[-2:])
        self.head = None

    @staticmethod
    def clone_at(path):
        """The git folder of an existing clone, or None: a repository without a remote is the store itself."""
        found = run("git", "-C", path, "rev-parse", "--absolute-git-dir", check=False) if Path(path).is_dir() else None
        if not found or found.returncode:
            return None
        folder = found.stdout.decode().strip()
        return folder if text("git", "--git-dir", folder, "remote").strip() else None

    def git(self, *args, **kwargs):
        return run("git", "--git-dir", self.dir, *args, env=self.index, **kwargs)

    def update(self):
        """Starts again from what is online now."""
        fetched = self.git("fetch", "-q", "--depth", "1", self.remote, "main", check=False)
        self.head = self.git("rev-parse", "FETCH_HEAD").stdout.decode().strip() if not fetched.returncode else None
        self.git("read-tree", *([self.head] if self.head else ["--empty"]))

    def read(self, path):
        shown = self.git("cat-file", "blob", f"{self.head}:{path}", check=False) if self.head else None
        return shown.stdout if shown and not shown.returncode else None

    def write(self, path, content):
        blob = self.git("hash-object", "-w", "--stdin", data=content).stdout.decode().strip()
        self.git("update-index", "--add", "--cacheinfo", f"100644,{blob},{path}")

    def remove(self, path):
        # Mode 0 takes the file out; --force-remove would ask for a working tree.
        self.git("update-index", "--index-info", data=f"0 {'0' * 40}\t{path}\n".encode())

    def push(self, message, branch="main"):
        tree = self.git("write-tree").stdout.decode().strip()
        who = [part for k, v in (("user.name", "Claude"), ("user.email", "noreply@anthropic.com"))
               if not self.git("config", k, check=False).stdout.strip() for part in ("-c", f"{k}={v}")]
        parent = ["-p", self.head] if self.head else []
        commit = run("git", *who, "--git-dir", self.dir, "commit-tree", tree, *parent, "-m", message, env=self.index).stdout.decode().strip()
        return self.git("push", "-q", self.remote, f"{commit}:refs/heads/{branch}", check=False)


def signing_key(store, folder):
    """The store's test key, made on the first release. It signs prototypes, never a Play Store app."""
    values = store.read(KEY)
    created = values is None
    if created:
        password = secrets.token_urlsafe(24)
        path = Path(folder) / "test.jks"
        run("keytool", "-genkeypair", "-keystore", path, "-storetype", "PKCS12", "-alias", "test", "-keyalg", "RSA", "-keysize", "3072",
            "-validity", "12000", "-storepass", password, "-keypass", password, "-dname", "CN=Test key, OU=Sidetrip")
        values = f"storeFile=test.jks\nstorePassword={password}\nkeyAlias=test\nkeyPassword={password}\n".encode()
        store.write(KEY, values)
        store.write("signing/test.jks", path.read_bytes())
    key = dict(line.split("=", 1) for line in values.decode().splitlines() if "=" in line)
    path = Path(folder) / key["storeFile"]
    if not created:
        path.write_bytes(store.read(f"signing/{key['storeFile']}"))
    return path, key


def sign(apk, tools, path, key, folder):
    signed = Path(folder) / "signed.apk"
    aligned = Path(folder) / "aligned.apk"
    run(tools["zipalign"], "-P", "16", "-f", "4", apk.path, aligned)
    secret = {"KS_PASS": key["storePassword"], "KEY_PASS": key["keyPassword"]}
    run(tools["apksigner"], "sign", "--ks", path, "--ks-key-alias", key["keyAlias"], "--ks-pass", "env:KS_PASS", "--key-pass", "env:KEY_PASS",
        "--out", signed, aligned, env=secret)
    return Apk(signed, tools)


class BigApks:
    """The APKs git cannot hold: each one in a GitHub release of the store, found again by its tag."""

    def __init__(self, store):
        self.hub = reports.GitHub(store.name)

    @staticmethod
    def tag(app, code, sha256):
        return f"{app}-{code}-{sha256[:7]}"

    def add(self, apk, signed, sha256):
        """Gives the id by which the Sidetrip app downloads it."""
        tag = self.tag(apk.id, apk.code, sha256)
        self.remove(tag)  # what a run cut short may have left
        release = self.hub.call("POST", "releases", {
            "tag_name": tag, "name": f"{apk.label} {apk.version} ({apk.code})", "prerelease": True,
            "body": "APK trop lourd pour git. L'app Sidetrip le télécharge d'ici ; ses nouveautés sont dans `app.json`."})
        try:
            file = signed.path.rename(signed.path.with_name(f"{apk.id}-{apk.code}.apk"))
            signed.path = file
            return self.hub.upload(release["id"], file)
        except BaseException:
            self.remove(tag)
            raise

    def remove(self, tag):
        release = self.hub.call("GET", f"releases/tags/{tag}", missing_ok=True)
        if release:
            self.hub.call("DELETE", f"releases/{release['id']}", missing_ok=True)
            self.hub.call("DELETE", f"git/refs/tags/{tag}", missing_ok=True)


def publish(args):
    tools = find_tools()
    apk = Apk(args.apk, tools)
    if apk.code <= 0:
        raise Stop("Cet APK n'a pas de versionCode : mets un entier positif dans le projet.")
    notes = []
    with tempfile.TemporaryDirectory() as folder:
        store = Store(args.store, folder)
        icon = Path(args.icon).read_bytes() if args.icon else apk.icon()
        signed = asset = None
        before = {}
        for attempt in range(5):
            store.update()
            if signed is None or store.read(KEY) is None:
                signed = apk if args.keep_signature else sign(apk, tools, *signing_key(store, folder), folder)
                size = signed.path.stat().st_size
                if size > MAX_ASSET:
                    raise Stop(f"{size / 1e6:.0f} Mo : GitHub refuse les fichiers de plus de 2 Go. Ne garde que arm64-v8a, ou active R8.")
            manifest = json.loads(store.read(f"apps/{apk.id}/app.json") or "{}")
            before = big_apks(manifest)
            check_code(manifest, apk, args)
            if size > MAX_APK and asset is None:
                asset = BigApks(store).add(apk, signed, sha256(signed.path))
            code = add_release(store, manifest, apk, signed, args, notes, icon, asset)
            pushed = store.push(f"{manifest['name']} {apk.version} ({code})")
            if not pushed.returncode:
                break
            reason = pushed.stderr.decode(errors="replace")
            if not re.search(r"fetch first|non-fast-forward|stale info|cannot lock ref|failed to update ref", reason):
                branch = f"claude/publish-{apk.id}-{code}"
                if store.push(f"{manifest['name']} {apk.version} ({code})", branch).returncode:
                    raise Stop(f"GitHub refuse l'envoi : {reason.strip()[-500:]}")
                notes.append(f"L'envoi sur main est refusé : la version attend dans la branche {branch}, à fusionner dans main.")
                break
        else:
            raise Stop("Le dépôt change sans arrêt : relance la commande.")
        # The phone may still read the former app.json until now: what it names goes last.
        for tag in before.keys() - big_apks(manifest).keys():
            BigApks(store).remove(tag)
    release = manifest["releases"][0] if manifest["releases"][0]["versionCode"] == apk.code else next(r for r in manifest["releases"] if r["versionCode"] == apk.code)
    return {"app": manifest["name"], "id": apk.id, "release": release, "notes": list(dict.fromkeys(notes))}


def sha256(path):
    with path.open("rb") as content:
        return hashlib.file_digest(content, "sha256").hexdigest()


def big_apks(manifest):
    """tag -> asset, for the versions of this app kept in GitHub releases"""
    return {BigApks.tag(manifest["id"], r["versionCode"], r["sha256"]): r["asset"] for r in manifest.get("releases", []) if r.get("asset")}


def check_code(manifest, apk, args):
    """Before anything is sent: Android only takes a higher versionCode."""
    codes = [r["versionCode"] for r in manifest.get("releases", [])]
    if args.replace:
        return
    if apk.code in codes:
        raise Stop(f"La version {apk.code} est déjà publiée : augmente versionCode, ou ajoute --replace.")
    if codes and apk.code < max(codes):
        raise Stop(f"versionCode {apk.code} est plus petit que celui déjà publié ({max(codes)}) : Android refuserait la mise à jour.")


def add_release(store, manifest, apk, signed, args, notes, icon, asset=None):
    folder = f"apps/{apk.id}"
    releases = manifest.setdefault("releases", [])
    manifest.setdefault("schema", 1)
    manifest["id"] = apk.id
    manifest["name"] = args.name or manifest.get("name") or apk.label
    if args.source:
        manifest["source"] = args.source
    others = [r for r in releases if r["versionCode"] != apk.code]
    newest = max((r["versionCode"] for r in others), default=0)
    size = signed.path.stat().st_size
    certificate = signed.certificate()
    before = next((r.get("certSha256") for r in others if r["versionCode"] == newest), None)
    if before and certificate and before != certificate:
        notes.append("La signature change : il faudra désinstaller l'app avant de mettre à jour, et ses données seront perdues.")
    if asset:
        notes.append("Trop lourd pour git, l'APK est dans une release GitHub du store : il faut Sidetrip 0.2.0 ou plus sur le téléphone.")
    elif size > WARN_APK:
        notes.append(f"{size / 1e6:.0f} Mo : c'est lourd pour un dépôt Git, arm64-v8a seul suffit pour un téléphone récent.")
    release = {
        "versionCode": apk.code,
        "versionName": apk.version,
        "publishedAt": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "apk": f"{apk.code}.apk",
        "asset": asset,
        "size": size,
        "sha256": sha256(signed.path),
        "certSha256": certificate,
        "minSdk": apk.min_sdk,
        "summary": args.summary,
        "changes": args.change,
        "checks": args.check,
        "fixes": args.fixes,
        "commit": args.commit,
    }
    manifest["releases"] = sorted(others + [{k: v for k, v in release.items() if v not in (None, [], "")}], key=lambda r: -r["versionCode"])
    if not asset:
        store.write(f"{folder}/{apk.code}.apk", signed.path.read_bytes())
    if icon:
        store.write(f"{folder}/icon.png", icon)
    elif not store.read(f"{folder}/icon.png"):
        notes.append("Aucune icône trouvée dans l'APK : ajoute --icon avec un PNG carré d'au moins 192 px.")
    # Old APKs go, their notes stay: the history remains readable in the app.
    for old in manifest["releases"][args.keep:]:
        if not old.pop("asset", None):
            store.remove(f"{folder}/{old['apk']}")
    store.write(f"{folder}/app.json", (json.dumps(manifest, ensure_ascii=False, indent=2) + "\n").encode())
    return apk.code


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--store", required=True, help="owner/name, address or clone of the store repository")
    parser.add_argument("--apk", required=True)
    parser.add_argument("--summary", help="what changed, in three or four words, in lower case")
    parser.add_argument("--change", action="append", default=[], help="one line of the release notes; repeat")
    parser.add_argument("--check", action="append", default=[], help="one thing the tester should try; repeat")
    parser.add_argument("--fixes", type=int, nargs="*", default=[], help="numbers of the reports this version answers")
    parser.add_argument("--name", help="name shown in the store, the app's own by default")
    parser.add_argument("--source", help="owner/name of the repository that holds the code")
    parser.add_argument("--commit")
    parser.add_argument("--icon", help="square PNG, when the APK has none that can be read")
    parser.add_argument("--keep", type=int, default=5, help="how many APKs to keep per app (5)")
    parser.add_argument("--replace", action="store_true", help="publish the same versionCode again")
    parser.add_argument("--keep-signature", action="store_true", help="do not sign again with the store's key")
    args = parser.parse_args()
    if args.keep < 1:
        parser.error("--keep must be at least 1")
    try:
        done = publish(args)
    except (Stop, reports.Stop) as problem:
        sys.exit(f"Erreur : {problem}")
    release = done["release"]
    print(f"{done['app']} {release['versionName']} ({release['versionCode']}) publiée, {release['size'] / 1e6:.0f} Mo.")
    for note in done["notes"]:
        print(f"Attention : {note}")
    for number in release.get("fixes", []):
        print(f'Reste à l\'annoncer : reports.py … fixed {number} --release {release["versionCode"]} "ce qui a changé"')


if __name__ == "__main__":
    main()
