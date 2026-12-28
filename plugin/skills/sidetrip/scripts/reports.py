#!/usr/bin/env python3
"""Read and answer the reports sent from the Sidetrip app. They are GitHub issues of the store.

    reports.py --store owner/apk-store list
    reports.py --store owner/apk-store show 12
    reports.py --store owner/apk-store take 12
    reports.py --store owner/apk-store ask 12 "Tu touches une fois ou plusieurs ?" --choice "Une fois" --choice "Plusieurs"
    reports.py --store owner/apk-store fixed 12 --release 7 "La balle ne traverse plus la raquette."
    reports.py --store owner/apk-store drop 12 "Je n'ai pas accès au dépôt du code."

Uses the gh command, or a token in GH_TOKEN. Only the Python standard library is needed.
"""
import argparse
import base64
import datetime
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

IN_PROGRESS, QUESTION, TO_VALIDATE = "in-progress", "question", "to-validate"
STATUSES = {IN_PROGRESS, QUESTION, TO_VALIDATE}
#: A session that stopped without a word must not hold a report for ever.
ABANDONED = datetime.timedelta(hours=2)
MARKER = re.compile(r"<!--\s*sidetrip\s+(\{.*?\})\s*-->", re.S)


class Stop(Exception):
    pass


class GitHub:
    def __init__(self, repo):
        self.repo = repo
        self.base = os.environ.get("GITHUB_API_URL")
        self.token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
        self.gh = None if self.base else shutil.which("gh")
        if not self.gh and not self.token:
            raise Stop("Ni gh ni GH_TOKEN ici. Fais la même chose avec les outils GitHub de la session : le format est dans references/protocol.md.")

    def call(self, method, path, body=None, raw=False, missing_ok=False):
        accept = "application/vnd.github.raw+json" if raw else "application/vnd.github+json"
        data = json.dumps(body).encode() if body is not None else None
        path = f"repos/{self.repo}/{path}"
        if self.gh:
            command = [self.gh, "api", "-X", method, "-H", f"Accept: {accept}", path] + (["--input", "-"] if data else [])
            done = subprocess.run(command, input=data, capture_output=True)
            answer, error = done.stdout, done.stderr.decode(errors="replace").strip() if done.returncode else None
            if error and missing_ok and "404" in error:
                return None
        else:
            request = urllib.request.Request(f"{self.base or 'https://api.github.com'}/{path}", data, method=method, headers={
                "Accept": accept, "Authorization": f"Bearer {self.token}", "Content-Type": "application/json", "User-Agent": "sidetrip"})
            answer, error = b"", None
            try:
                with urllib.request.urlopen(request, timeout=60) as response:
                    answer = response.read()
            except urllib.error.HTTPError as failure:
                if missing_ok and failure.code == 404:
                    return None
                error = f"HTTP {failure.code} {failure.read().decode(errors='replace')[:300]}"
        if error:
            raise Stop(f"GitHub refuse {method} {path} : {error}")
        return answer if raw else json.loads(answer or b"null")

    def upload(self, release, file):
        """Adds a file to a GitHub release and gives its id. It goes from the disk to GitHub, never whole in memory."""
        base = self.base or "https://uploads.github.com"
        url = f"{base}/repos/{self.repo}/releases/{release}/assets?name={urllib.parse.quote(file.name)}"
        kind = "application/vnd.android.package-archive"
        if self.gh:
            done = subprocess.run([self.gh, "api", "-X", "POST", "-H", f"Content-Type: {kind}", url, "--input", str(file)], capture_output=True)
            if done.returncode:
                raise Stop(f"GitHub refuse l'envoi de {file.name} : {done.stderr.decode(errors='replace').strip()[-300:]}")
            return json.loads(done.stdout)["id"]
        with file.open("rb") as content:
            request = urllib.request.Request(url, content, method="POST", headers={
                "Authorization": f"Bearer {self.token}", "Content-Type": kind, "Content-Length": str(file.stat().st_size), "User-Agent": "sidetrip"})
            try:
                with urllib.request.urlopen(request, timeout=600) as response:
                    return json.loads(response.read())["id"]
            except urllib.error.HTTPError as failure:
                raise Stop(f"GitHub refuse l'envoi de {file.name} : HTTP {failure.code} {failure.read().decode(errors='replace')[:300]}")

    def pages(self, path):
        items, page = [], 1
        while True:
            batch = self.call("GET", f"{path}{'&' if '?' in path else '?'}per_page=100&page={page}")
            items += batch
            if len(batch) < 100:
                return items
            page += 1

    def picture(self, path):
        """In base64: gh takes a raw picture for text and stops at its first odd byte."""
        file = self.call("GET", f"contents/{path}?ref=feedback")
        # Above 1 MB, GitHub gives the content by its blob only.
        return base64.b64decode(file.get("content") or self.call("GET", f"git/blobs/{file['sha']}")["content"])

    def issue(self, number):
        return self.call("GET", f"issues/{number}")

    def comment(self, number, text, **meta):
        marker = json.dumps({"from": "claude", **{k: v for k, v in meta.items() if v}}, ensure_ascii=False)
        # "-->" inside a text would close the comment early.
        marker = marker.replace("--", "-\\u002d").replace(">", "\\u003e")
        self.call("POST", f"issues/{number}/comments", {"body": f"{text.strip()}\n\n<!-- sidetrip {marker} -->"})

    def status(self, number, wanted):
        """At most one status at a time; none means that the report waits for a session."""
        labels = names(self.issue(number))
        for label in STATUSES & set(labels) - {wanted}:
            self.call("DELETE", f"issues/{number}/labels/{urllib.parse.quote(label)}", missing_ok=True)
        if wanted and wanted not in labels:
            self.call("POST", f"issues/{number}/labels", {"labels": [wanted]})


def names(issue):
    return [label["name"] for label in issue["labels"]]


def split(body):
    """The text written by a human, and what the app or Claude added for the machine."""
    body = (body or "").replace("\r\n", "\n")
    markers = MARKER.findall(body)
    try:
        meta = json.loads(markers[-1]) if markers else {}
    except ValueError:
        meta = {}
    text = re.sub(r"!\[[^]]*]\([^)]*\)", "", MARKER.sub("", body).replace("<!-- context -->", ""))
    return re.sub(r"\n{3,}", "\n\n", text).strip(), meta


def age(issue):
    updated = datetime.datetime.fromisoformat(issue["updated_at"].replace("Z", "+00:00"))
    return datetime.datetime.now(datetime.timezone.utc) - updated


def waiting(issue):
    labels = set(names(issue))
    if labels & {QUESTION, TO_VALIDATE}:
        return False
    return IN_PROGRESS not in labels or age(issue) > ABANDONED


def show_list(hub, args):
    issues = [i for i in hub.pages("issues?state=open&sort=created&direction=asc") if "pull_request" not in i]
    if args.auto:
        issues = [i for i in issues if i["assignees"]]
    if not args.all:
        issues = [i for i in issues if waiting(i)]
    if not issues:
        print("Aucun retour en attente.")
    for issue in issues:
        _, meta = split(issue["body"])
        status = next((s for s in (QUESTION, TO_VALIDATE, IN_PROGRESS) if s in names(issue)), "à traiter")
        print(f"#{issue['number']}  {status:<11}  {meta.get('app', '?')} {meta.get('versionName', '')}  [{meta.get('kind', '?')}]  {issue['title']}")


def show(hub, args):
    issue = hub.issue(args.number)
    folder = Path(args.pictures or tempfile.mkdtemp(prefix=f"sidetrip-{args.number}-"))
    folder.mkdir(parents=True, exist_ok=True)
    print(f"#{issue['number']} {issue['title']}  ({issue['state']}, {', '.join(names(issue)) or 'sans label'})")
    body, meta = split(issue["body"])
    if meta.get("app"):
        manifest = hub.call("GET", f"contents/apps/{meta['app']}/app.json", raw=True, missing_ok=True)
        manifest = json.loads(manifest) if manifest else {}
        release = next((r for r in manifest.get("releases", []) if r["versionCode"] == meta.get("versionCode")), {})
        print(f"App : {manifest.get('name', meta['app'])} ({meta['app']}), version {meta.get('versionName')} ({meta.get('versionCode')})")
        print(f"Code : {manifest.get('source', 'dépôt non renseigné')}, commit {release.get('commit', 'inconnu')}")
        newest = manifest.get("releases", [{}])[0].get("versionCode")
        if newest and newest != meta.get("versionCode"):
            print(f"Attention : la dernière version publiée est la {newest}, le problème y est peut-être déjà corrigé.")
    for entry in [issue] + hub.pages(f"issues/{args.number}/comments"):
        text, meta = split(entry["body"])
        author = {"tester": "Testeur", "claude": "Claude"}.get(meta.get("from"), entry["user"]["login"])
        print(f"\n--- {author}, {entry['created_at']}\n{text}")
        for path in meta.get("captures", []):
            file = folder / Path(path).name
            file.write_bytes(hub.picture(path))
            print(f"Capture à regarder : {file}")


def take(hub, args):
    issue = hub.issue(args.number)
    if issue["state"] != "open" or not waiting(issue):
        raise Stop(f"Le retour #{args.number} est fermé, attend le testeur ou est déjà pris par une autre session : passe au suivant.")
    hub.status(args.number, None)
    hub.status(args.number, IN_PROGRESS)
    print(f"#{args.number} est à toi.")


def ask(hub, args):
    hub.comment(args.number, args.text, choices=args.choice[:3])
    hub.status(args.number, QUESTION)
    print(f"Question posée sur #{args.number}. La réponse relancera la tâche : ne l'attends pas.")


def fixed(hub, args):
    hub.comment(args.number, args.text, release=args.release)
    hub.status(args.number, TO_VALIDATE)
    print(f"#{args.number} attend la validation du testeur.")


def say(hub, args):
    hub.comment(args.number, args.text)
    print(f"Message ajouté à #{args.number}.")


def drop(hub, args):
    hub.comment(args.number, args.text)
    hub.status(args.number, None)
    print(f"#{args.number} est rendu.")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--store", required=True, help="owner/name of the store repository")
    commands = parser.add_subparsers(dest="command", required=True)
    command = commands.add_parser("list", help="reports that wait for Claude")
    command.add_argument("--all", action="store_true", help="also those that wait for the tester or are being handled")
    command.add_argument("--auto", action="store_true", help="only those the tester handed to the automatic task")
    command.set_defaults(run=show_list)
    command = commands.add_parser("show", help="the whole thread, with its pictures on disk")
    command.add_argument("number", type=int)
    command.add_argument("--pictures", help="folder for the pictures")
    command.set_defaults(run=show)
    command = commands.add_parser("take", help="mark a report as being handled")
    command.add_argument("number", type=int)
    command.set_defaults(run=take)
    for name, run, help_text in (("ask", ask, "ask the tester something"), ("fixed", fixed, "announce the version that fixes it"),
                                 ("say", say, "add a message"), ("drop", drop, "give the report back, and say why")):
        command = commands.add_parser(name, help=help_text)
        command.add_argument("number", type=int)
        command.add_argument("text")
        if name == "ask":
            command.add_argument("--choice", action="append", default=[], help="ready-made answer, three at most")
        if name == "fixed":
            command.add_argument("--release", type=int, required=True, help="versionCode that carries the fix")
        command.set_defaults(run=run)
    args = parser.parse_args()
    store = re.sub(r"^(https://github\.com/|git@github\.com:)|\.git$", "", args.store.strip())
    try:
        args.run(GitHub(store), args)
    except Stop as problem:
        sys.exit(f"Erreur : {problem}")


if __name__ == "__main__":
    main()
