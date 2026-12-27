"""Builds one diff of a checkout as webcompanion items and opens it as a page.

Each changed file is one item, `file:<n>`: both whole texts and git's own line ranges, so the page shows the file whole.
`__files__` lists them, `__meta__` names the checkout and the two sides. A page of the files on disk is kept up to date by
`live.py`; one of two commits or a pull request by running this again with `--sid`.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
from pathlib import Path

from webcompanion import api as wc

KIND = "web-diff"
STATIC = Path(__file__).resolve().parent / "static"
IMPORTS = json.loads((STATIC / "imports.json").read_text())
WORKTREE = "worktree"
INDEX = ""  # as a base: what is staged, so the diff to the files on disk holds only what is not
MAX_TEXT = 900_000  # a file over this is listed and not shown: an item holds 2 MB, both sides and JSON escapes included
LANGS = {
    "java": "java", "kt": "kotlin", "kts": "kotlin", "groovy": "groovy", "gradle": "groovy", "scala": "scala",
    "ts": "typescript", "mts": "typescript", "tsx": "tsx", "js": "javascript", "mjs": "javascript", "cjs": "javascript",
    "jsx": "jsx", "vue": "vue", "py": "python", "yml": "yaml", "yaml": "yaml", "json": "json", "sql": "sql",
    "sh": "shellscript", "bash": "shellscript", "zsh": "shellscript", "xml": "xml", "bpmn": "xml", "svg": "xml",
    "html": "html", "css": "css", "scss": "scss", "properties": "properties", "md": "markdown", "go": "go",
    "rs": "rust", "toml": "toml", "c": "c", "h": "c", "cpp": "cpp", "hpp": "cpp", "cs": "csharp", "swift": "swift",
    "rb": "ruby", "php": "php", "graphql": "graphql", "proto": "proto", "tf": "hcl", "hcl": "hcl",
}
TYPE_RE = re.compile(r"^(?:(?:public|protected|private|internal|abstract|final|sealed|non-sealed|static|strictfp|open|data)\s+)*"
                     r"(class|interface|enum|record|@interface|object)\s+\w", re.M)
HUNK_RE = re.compile(r"^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@")


def git(repo: str, *args: str, ok=(0,)) -> bytes:
    # No optional locks: a diff must never write the index of the checkout it reads.
    env = dict(os.environ, GIT_OPTIONAL_LOCKS="0", LC_ALL="C")
    r = subprocess.run(["git", "-C", repo, *args], capture_output=True, env=env)
    if r.returncode not in ok:
        raise ValueError("git %s: %s" % (args[0], r.stderr.decode(errors="replace").strip()))
    return r.stdout


def language(path: str) -> str:
    name = path.rsplit("/", 1)[-1]
    if name.startswith("Dockerfile"):
        return "docker"
    if name == "Makefile":
        return "make"
    return LANGS.get(name.rsplit(".", 1)[-1].lower(), "") if "." in name else ""


def kind(path: str, text: str) -> str:
    """What a file is, for its icon: a Java or Kotlin type's kind, else its language."""
    lang = language(path)
    if lang in ("java", "kotlin"):
        m = TYPE_RE.search(text)
        return {"@interface": "annotation", "object": "class"}.get(m[1], m[1]) if m else "class"
    return lang


def name_status(raw: bytes) -> list[dict]:
    parts = raw.decode("utf-8", "replace").split("\0")
    out, i = [], 0
    while i < len(parts) and parts[i]:
        status = parts[i][0]
        if status in "RC":
            out.append({"status": "R" if status == "R" else "A", "old": parts[i + 1], "path": parts[i + 2]})
            i += 3
        else:
            out.append({"status": status, "old": parts[i + 1], "path": parts[i + 1]})
            i += 2
    return out


def hunks(patch: str) -> list[list[int]]:
    """[old start, old count, new start, new count], 1-based; a side with no lines starts after the line git names."""
    out = []
    for line in patch.splitlines():
        m = HUNK_RE.match(line)
        if m:
            a, b, c, d = (int(x) if x is not None else 1 for x in m.groups())
            out.append([a if b else a + 1, b, c if d else c + 1, d])
    return out


def text_of(data: bytes) -> str | None:
    """None for what cannot be shown as text."""
    return None if b"\0" in data[:8000] or len(data) > MAX_TEXT else data.decode("utf-8", "replace")


def mark_of(data: bytes, text: str | None) -> str | None:
    """Names the content a page may edit; None for what a browser would not write back byte for byte."""
    return hashlib.sha256(data).hexdigest() if text is not None and "\r" not in text and text.encode() == data else None


def collect(repo: str, base: str, head: str, known: dict | None = None) -> list[dict]:
    """Every changed file. `known` keeps what git said about contents already read, for a caller that asks again and again."""
    known = {} if known is None else known

    def once(key, read):
        if key not in known:
            known[key] = read()
        return known[key]

    rng = [*([base] if base != INDEX else []), *([head] if head != WORKTREE else [])]
    files = name_status(git(repo, "diff", "-z", "-M", "--name-status", *rng, "--"))
    # Git names a file in the middle of a merge twice, and nothing single is staged for it.
    merging = {f["path"] for f in files if f["status"] == "U"} if base == INDEX else set()
    files = [f for f in files if f["path"] not in merging]
    if head == WORKTREE:
        new = git(repo, "ls-files", "--others", "--exclude-standard", "-z").decode("utf-8", "replace")
        files += [{"status": "A", "old": p, "path": p, "untracked": True} for p in new.split("\0") if p]
    for f in files:
        show = lambda: git(repo, "show", "%s:%s" % (base, f["old"]))
        left = b"" if f["status"] == "A" else show() if base == INDEX else once(("left", f["old"]), show)
        disk = Path(repo, f["path"])
        if f["status"] == "D":
            right = b""
        elif head == WORKTREE:
            right = os.readlink(disk).encode() if disk.is_symlink() else disk.read_bytes() if disk.is_file() else b""
        else:
            right = git(repo, "show", "%s:%s" % (head, f["path"]))
        f["left"], f["right"] = text_of(left), text_of(right)
        f["mark"] = mark_of(right, f["right"]) if head == WORKTREE and f["status"] != "D" and not disk.is_symlink() else None
        f["lang"], f["kind"] = language(f["path"]), kind(f["path"], f["right"] or f["left"] or "")
        if f["left"] is None or f["right"] is None:
            f.update(left="", right="", binary=True, hunks=[], add=0, gone=0)
            continue
        if f["status"] in "AD":
            n = len(split_lines(f["left"] or f["right"]))
            f["hunks"] = [[1, n, 1, 0]] if f["status"] == "D" else [[1, 0, 1, n]]
        else:
            names = [f["old"], f["path"]] if f["old"] != f["path"] else [f["path"]]
            f["hunks"] = once((*names, hashlib.sha256(left).digest(), hashlib.sha256(right).digest()), lambda: hunks(
                git(repo, "diff", "-U0", "-M", "--histogram", "--no-color", "--no-ext-diff", *rng, "--", *names).decode("utf-8", "replace")))
        f["gone"], f["add"] = sum(h[1] for h in f["hunks"]), sum(h[3] for h in f["hunks"])
        if f["status"] not in "AD":
            f["gone"], f["add"] = without_imports(f)
            f["quiet"] = bool(f["hunks"]) and not f["gone"] and not f["add"]
    return sorted(files, key=lambda f: f["path"])


def split_lines(text: str) -> list[str]:
    lines = text.split("\n")
    return lines[:-1] if lines and lines[-1] == "" else lines


def import_lines(lines: list[str], lang: str) -> set[int]:
    """The lines (from 1) that import something, as importLines of static/rows.js finds them."""
    rule, out, i = IMPORTS.get(lang), set(), 0
    while rule and i < len(lines):
        end = i
        if re.search(rule["start"], lines[i]):
            depth, seen = 0, False
            for j in range(i, min(len(lines), i + 200)):
                depth += len(re.findall(r"[({]", lines[j])) - len(re.findall(r"[)}]", lines[j]))
                seen = seen or bool(re.search(rule.get("has", ""), lines[j]))
                if depth <= 0 and seen:
                    end = j
                    break
            out.update(range(i + 1, end + 2))
        i = end + 1
    return out


def without_imports(f: dict) -> tuple[int, int]:
    """The removed and added lines that are no imports; a blank line that comes or goes with them does not count either."""
    sides = [(split_lines(f[s]), import_lines(split_lines(f[s]), f["lang"])) for s in ("left", "right")]
    n = [0, 0]
    for h in f["hunks"]:
        rest = [[i for i in range(h[2 * k], h[2 * k] + h[2 * k + 1]) if i not in sides[k][1]] for k in (0, 1)]
        if len(rest[0]) + len(rest[1]) < h[1] + h[3] and not any(sides[k][0][i - 1].strip() for k in (0, 1) for i in rest[k]):
            continue
        n = [n[k] + len(rest[k]) for k in (0, 1)]
    return n[0], n[1]


class Page:
    """What an open page holds. A file keeps its item for as long as the page lives, and only a changed one is sent."""

    def __init__(self, sid: str):
        self.sid, self.known, self.sent = sid, {}, {}
        now = wc.get_item(sid, "__files__", allow_missing=True)
        self.ids = {(kind, f["path"]): f["id"] for kind, key in (("file", "files"), ("unstaged", "unstaged")) for f in now["body"].get(key) or []} if now else {}

    def id_of(self, path: str, kind: str = "file") -> str:
        if (kind, path) not in self.ids:
            self.ids[kind, path] = "%s:%d" % (kind, 1 + max((int(i.rsplit(":", 1)[1]) for (k, _), i in self.ids.items() if k == kind), default=-1))
        return self.ids[kind, path]

    def show(self, files: list[dict], meta: dict | None = None, unstaged: list[dict] | None = None) -> None:
        """`unstaged` is the second list of a page of the files on disk: what is not staged, against what is."""
        lists, body = {}, {}
        for kind, key, some in (("file", "files", files), ("unstaged", "unstaged", unstaged)):
            if some is None:
                continue
            lists[key] = [dict({k: f[k] for k in ("path", "old", "status", "kind", "add", "gone")}, id=self.id_of(f["path"], kind), quiet=f.get("quiet", False)) for f in some]
            body |= {self.id_of(f["path"], kind): {k: f[k] for k in ("path", "lang", "left", "right", "hunks", "mark")} | {"binary": f.get("binary", False)}
                     for f in some}
        rest = {"__files__": lists} | ({"__meta__": meta} if meta else {})
        mark = {k: hashlib.sha256(json.dumps(v).encode()).digest() for k, v in (body | rest).items()}
        new = [k for k in body if self.sent.get(k) != mark[k]]
        if not new and self.sent.get("__files__") == mark["__files__"] and not meta:
            return
        # A few files at a time: one request with every text of a large branch would outlive the client's timeout.
        for i in range(0, len(new), 20):
            wc.put_items(self.sid, {k: body[k] for k in new[i:i + 20]}, kind=KIND)
        wc.put_items(self.sid, rest, kind=KIND, replace=True, keep=[k for k in (*body, "__meta__", "__live__", "__edit__", "__saved__", "__point__", "__here__") if k not in rest])
        self.sent = mark


def pull_request(repo: str, ref: str) -> dict:
    """A pull request's two sides, fetched without touching the checkout: no branch, no file and no FETCH_HEAD changes."""
    r = subprocess.run(["gh", "pr", "view", ref, "--json", "number,title,url,baseRefName,baseRefOid,headRefOid"],
                       cwd=repo, capture_output=True, text=True)
    if r.returncode:
        raise ValueError("gh pr view %s: %s" % (ref, r.stderr.strip()))
    pr = json.loads(r.stdout)
    git(repo, "fetch", "-q", "--no-tags", "--no-write-fetch-head", "origin", "refs/heads/" + pr["baseRefName"], "refs/pull/%d/head" % pr["number"])
    pr["base"] = git(repo, "merge-base", pr["baseRefOid"], pr["headRefOid"]).decode().strip()
    return pr


def push(cwd: str, base: str, head: str, *, pr: str | None = None, title: str | None = None, sid: str | None = None) -> dict:
    repo = git(cwd, "rev-parse", "--show-toplevel").decode().strip()
    of = pull_request(repo, pr) if pr else None
    if of:
        base, head, title = of["base"], of["headRefOid"], title or "#%d %s" % (of["number"], of["title"])
    base_sha = git(repo, "rev-parse", "--verify", base + "^{commit}").decode().strip()
    live = head == WORKTREE
    head_sha = WORKTREE if live else git(repo, "rev-parse", "--verify", head + "^{commit}").decode().strip()
    files = collect(repo, base_sha, head_sha)
    if not files and not live:
        raise ValueError("nothing differs between %s and %s" % (base, head))
    name = title or "%s: %s..%s" % (Path(repo).name, base, head)
    res = wc.create_or_attach(KIND, repo, title=name, slug=sid)
    sid = res["sid"]
    wc.register_assets(sid, str(STATIC), "page.js", kind=KIND)
    Page(sid).show(files, {"checkout": repo, "base": base_sha, "head": head_sha, "title": res.get("title") or name,
                           "font": os.environ.get("WEB_DIFF_FONT", ""),
                           "pr": {"number": of["number"], "url": of["url"]} if of else None},
                   collect(repo, INDEX, WORKTREE) if live else None)
    if live:
        from skills.web_diff import live as follower
        follower.start(sid)
    wake = wc.wake_to(sid, kind=KIND)
    out = {"sid": sid, "slug": res.get("slug"), "url": res["url"], "files": len(files), "live": live}
    if wake.get("note"):
        out["note"] = wake["note"]
    return out


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(prog="web_diff.push", description=__doc__.splitlines()[0])
    ap.add_argument("--cwd", default=".", help="the checkout")
    ap.add_argument("--base", default="HEAD", help="the left side, any revision")
    ap.add_argument("--head", default=WORKTREE, help="the right side: a revision, or 'worktree' for the files on disk")
    ap.add_argument("--pr", help="a pull request's number or address, in place of --base and --head")
    ap.add_argument("--title")
    ap.add_argument("--sid", help="bring this open page up to date instead of making a new one")
    a = ap.parse_args(argv)
    res, rc = wc.run_cli("web_diff push", push, a.cwd, a.base, a.head, pr=a.pr, title=a.title, sid=a.sid, also=(ValueError,))
    if not rc:
        print(json.dumps(res, indent=2))
    return rc


if __name__ == "__main__":
    sys.exit(main())
