#!/usr/bin/env python3
"""A tiny GitHub for tests: the few API routes Sidetrip uses, on top of a local git repository.

    python3 tools/fake_github.py /tmp/apk-store.git --port 8080

The repository is a bare one; anything can be pushed to it while the server runs. Issues and releases
live in memory. The only accepted token is "test-token".
"""
import argparse
import base64
import hashlib
import json
import re
import subprocess
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, unquote, urlparse

TOKEN = "test-token"
LOGIN = "tester"
LOCK = threading.RLock()


def now():
    return time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())


class Store:
    def __init__(self, git_dir, full_name):
        self.git_dir, self.full_name = git_dir, full_name
        self.issues, self.comments, self.next_id = {}, {}, 1000
        self.releases, self.assets = {}, {}

    def git(self, *args, data=None, env=None):
        done = subprocess.run(["git", "--git-dir", self.git_dir, *args], input=data, capture_output=True, env=env)
        if done.returncode:
            raise LookupError(done.stderr.decode(errors="replace"))
        return done.stdout

    def tree(self, ref):
        lines = self.git("ls-tree", "-r", "-t", "-l", ref).decode().splitlines()
        entries = []
        for line in lines:
            meta, path = line.split("\t", 1)
            mode, kind, sha, size = meta.split()
            entry = {"path": path, "mode": mode, "type": kind, "sha": sha}
            if kind == "blob":
                entry["size"] = int(size)
            entries.append(entry)
        return entries

    def put_file(self, path, content, message, branch):
        self.git("rev-parse", "--verify", f"refs/heads/{branch}")
        blob = self.git("hash-object", "-w", "--stdin", data=content).decode().strip()
        index = f"{self.git_dir}/tmp-index-{threading.get_ident()}"
        env = {"GIT_INDEX_FILE": index, "PATH": "/usr/bin:/bin:/usr/local/bin", "HOME": "/tmp"}
        for key in ("AUTHOR", "COMMITTER"):
            env[f"GIT_{key}_NAME"], env[f"GIT_{key}_EMAIL"] = "Phone", "phone@example.com"
        self.git("read-tree", branch, env=env)
        self.git("update-index", "--add", "--cacheinfo", f"100644,{blob},{path}", env=env)
        tree = self.git("write-tree", env=env).decode().strip()
        parent = self.git("rev-parse", branch).decode().strip()
        commit = self.git("commit-tree", tree, "-p", parent, "-m", message, env=env).decode().strip()
        self.git("update-ref", f"refs/heads/{branch}", commit)
        return commit

    def new_id(self):
        self.next_id += 1
        return self.next_id

    def issue(self, number):
        issue = self.issues.get(number)
        if issue is None:
            raise LookupError("no such issue")
        return {**issue, "comments": len(self.comments.get(number, []))}


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    store = None

    def log_message(self, pattern, *args):
        sys.stderr.write("%s %s\n" % (self.log_date_time_string(), pattern % args))

    def answer(self, code, body=None, kind="application/json; charset=utf-8", headers=None):
        data = b"" if body is None else body if isinstance(body, bytes) else json.dumps(body).encode()
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("x-ratelimit-remaining", "4999")
        for key, value in (headers or {}).items():
            self.send_header(key, value)
        self.end_headers()
        self.wfile.write(data)

    def handle_any(self):
        length = int(self.headers.get("Content-Length") or 0)
        content = self.rfile.read(length)
        is_json = "json" in (self.headers.get("Content-Type") or "json")
        payload = content if not is_json else json.loads(content) if length else {}
        if self.headers.get("Authorization") != f"Bearer {TOKEN}":
            return self.answer(401, {"message": "Bad credentials"})
        url = urlparse(self.path)
        if url.path == "/user":
            return self.answer(200, {"login": LOGIN, "type": "User"})
        query = {k: v[0] for k, v in parse_qs(url.query).items()}
        prefix = f"/repos/{self.store.full_name}"
        if not (url.path == prefix or url.path.startswith(prefix + "/")):
            return self.answer(404, {"message": "Not Found"})
        path = unquote(url.path[len(prefix):]).strip("/")
        with LOCK:
            try:
                return self.route(self.command, path, query, payload)
            except LookupError as error:
                return self.answer(404, {"message": "Not Found", "detail": str(error)})

    do_GET = do_POST = do_PATCH = do_PUT = do_DELETE = handle_any

    def route(self, method, path, query, payload):
        store = self.store
        raw = "raw" in (self.headers.get("Accept") or "")
        if path == "" and method == "GET":
            return self.answer(200, {
                "full_name": store.full_name, "private": True, "default_branch": "main",
                "permissions": {"admin": True, "push": True, "pull": True},
            })
        if match := re.fullmatch(r"git/trees/(.+)", path):
            try:
                store.git("rev-parse", "--verify", f"refs/heads/{match[1]}")
            except LookupError:
                return self.answer(409, {"message": "Git Repository is empty."})
            body = {"sha": match[1], "tree": store.tree(match[1]), "truncated": False}
            etag = 'W/"%s"' % hashlib.sha256(json.dumps(body).encode()).hexdigest()
            if self.headers.get("If-None-Match") == etag:
                return self.answer(304, headers={"ETag": etag})
            return self.answer(200, body, headers={"ETag": etag})
        if match := re.fullmatch(r"git/blobs/([0-9a-f]{40})", path):
            data = store.git("cat-file", "blob", match[1])
            if raw:
                return self.answer(200, data, "application/vnd.github.raw+json; charset=utf-8")
            return self.answer(200, {"content": base64.b64encode(data).decode(), "encoding": "base64"})
        if match := re.fullmatch(r"git/ref/heads/(.+)", path):
            return self.answer(200, {"ref": f"refs/heads/{match[1]}", "object": {"sha": store.git("rev-parse", "--verify", f"refs/heads/{match[1]}").decode().strip()}})
        if path == "git/refs" and method == "POST":
            store.git("update-ref", payload["ref"], payload["sha"])
            return self.answer(201, {"ref": payload["ref"]})
        if path == "releases" and method == "POST":
            if any(r["tag_name"] == payload["tag_name"] for r in store.releases.values()):
                return self.answer(422, {"message": "Validation Failed", "errors": [{"code": "already_exists"}]})
            number = store.new_id()
            store.releases[number] = {"id": number, **payload}
            store.git("update-ref", f"refs/tags/{payload['tag_name']}", "refs/heads/main")
            return self.answer(201, store.releases[number])
        if match := re.fullmatch(r"releases/tags/(.+)", path):
            found = [r for r in store.releases.values() if r["tag_name"] == match[1]]
            return self.answer(200, found[0]) if found else self.answer(404, {"message": "Not Found"})
        if (match := re.fullmatch(r"releases/(\d+)/assets", path)) and method == "POST":
            number = store.new_id()
            store.assets[number] = (int(match[1]), payload)
            return self.answer(201, {"id": number, "name": query["name"], "size": len(payload)})
        if match := re.fullmatch(r"releases/assets/(\d+)", path):
            if int(match[1]) not in store.assets:
                return self.answer(404, {"message": "Not Found"})
            return self.answer(200, store.assets[int(match[1])][1], "application/octet-stream")
        if (match := re.fullmatch(r"releases/(\d+)", path)) and method == "DELETE":
            store.releases.pop(int(match[1]))
            store.assets = {k: v for k, v in store.assets.items() if v[0] != int(match[1])}
            return self.answer(204)
        if (match := re.fullmatch(r"git/refs/(tags/.+)", path)) and method == "DELETE":
            store.git("update-ref", "-d", f"refs/{match[1]}")
            return self.answer(204)
        if match := re.fullmatch(r"contents/(.+)", path):
            if method == "PUT":
                commit = store.put_file(match[1], base64.b64decode(payload["content"]), payload["message"], payload["branch"])
                return self.answer(201, {"commit": {"sha": commit}})
            data = store.git("cat-file", "blob", f"{query.get('ref', 'main')}:{match[1]}")
            return self.answer(200, data, "application/vnd.github.raw+json; charset=utf-8")
        if path == "issues":
            if method == "GET":
                issues = [store.issue(n) for n in store.issues]
                if "since" in query:
                    issues = [i for i in issues if i["updated_at"] >= query["since"]]
                issues.sort(key=lambda i: i["updated_at"], reverse=query.get("direction", "desc") == "desc")
                size, page = int(query.get("per_page", 30)), int(query.get("page", 1))
                return self.answer(200, issues[(page - 1) * size:page * size])
            number = max(store.issues, default=0) + 1
            store.issues[number] = {
                "id": store.new_id(), "number": number, "title": payload["title"], "body": payload.get("body"), "state": "open",
                "user": {"login": LOGIN, "type": "User"}, "labels": [{"name": n} for n in payload.get("labels", [])],
                "assignees": [],
                "created_at": now(), "updated_at": now(),
            }
            return self.answer(201, store.issue(number))
        if match := re.fullmatch(r"issues/(\d+)", path):
            number = int(match[1])
            if method == "PATCH":
                issue = store.issues[number]
                for key in ("title", "body", "state"):
                    if key in payload:
                        issue[key] = payload[key]
                if "labels" in payload:
                    issue["labels"] = [{"name": n} for n in payload["labels"]]
                issue["updated_at"] = now()
            return self.answer(200, store.issue(number))
        if match := re.fullmatch(r"issues/(\d+)/comments", path):
            number = int(match[1])
            store.issue(number)
            if method == "GET":
                return self.answer(200, store.comments.get(number, []))
            comment = {"id": store.new_id(), "body": payload["body"], "user": {"login": LOGIN, "type": "User"}, "created_at": now()}
            store.comments.setdefault(number, []).append(comment)
            store.issues[number]["updated_at"] = now()
            return self.answer(201, comment)
        if match := re.fullmatch(r"issues/(\d+)/labels", path):
            issue = store.issues[int(match[1])]
            known = [label["name"] for label in issue["labels"]]
            issue["labels"] += [{"name": n} for n in payload["labels"] if n not in known]
            issue["updated_at"] = now()
            return self.answer(200, issue["labels"])
        if match := re.fullmatch(r"issues/(\d+)/assignees", path):
            issue = store.issues[int(match[1])]
            others = [a for a in issue["assignees"] if a["login"] not in payload["assignees"]]
            added = [{"login": n, "type": "User"} for n in payload["assignees"]] if method == "POST" else []
            if added and others == issue["assignees"]:
                self.log_message("EVENT issues.assigned #%s", match[1])
            issue["assignees"] = others + added
            issue["updated_at"] = now()
            return self.answer(201 if method == "POST" else 200, store.issue(int(match[1])))
        if (match := re.fullmatch(r"issues/(\d+)/labels/(.+)", path)) and method == "DELETE":
            issue = store.issues[int(match[1])]
            if match[2] not in [label["name"] for label in issue["labels"]]:
                return self.answer(404, {"message": "Label does not exist"})
            issue["labels"] = [label for label in issue["labels"] if label["name"] != match[2]]
            issue["updated_at"] = now()
            return self.answer(200, issue["labels"])
        return self.answer(404, {"message": f"No route for {method} {path}"})


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("repository", help="path of a bare git repository")
    parser.add_argument("--port", type=int, default=8080)
    parser.add_argument("--name", default="tester/apk-store")
    args = parser.parse_args()
    Handler.store = Store(args.repository, args.name)
    print(f"http://127.0.0.1:{args.port}/repos/{args.name}  token: {TOKEN}", flush=True)
    ThreadingHTTPServer(("127.0.0.1", args.port), Handler).serve_forever()


if __name__ == "__main__":
    main()
