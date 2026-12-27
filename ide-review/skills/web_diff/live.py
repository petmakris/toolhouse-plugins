"""Follows a checkout for one open diff page: a saved file is on the page about a second later.

It also writes what is edited on the page to disk, only over the content the page was shown.

`push.py` starts one for each page that shows the files on disk. It is woken by the file system, never by a clock, and ends
when the page's session ends, the checkout goes, or nothing changed for a week. Its beat (`__live__`) lets the page tell
a follower that died from a checkout that is quiet.
"""
from __future__ import annotations

import fcntl
import hashlib
import json
import os
import queue
import signal
import subprocess
import sys
import tempfile
import threading
import time
import urllib.error
import urllib.request
from pathlib import Path

from webcompanion import api as wc

from skills.web_diff import push

QUIET_S, LONGEST_S = 0.25, 1.5  # a build or a checkout saves many files: wait for a pause, but not for long
BEAT_S = 60
IDLE_S = 7 * 86400
STALE_S = 5  # an edit older than this was given up on by its page
WATCHDOG = "watchdog>=6,<7"


EDIT = object()


def folder() -> Path:
    p = Path(tempfile.gettempdir()) / ("web-diff-live-%d" % os.getuid())
    p.mkdir(mode=0o700, exist_ok=True)
    return p


def start(sid: str) -> None:
    """A new follower for `sid`; it takes over from the one that runs."""
    # This process may run in an environment uv deletes when it ends: the follower must not find its Python there.
    here = [os.path.realpath(p) for p in (sys.prefix, os.environ.get("VIRTUAL_ENV") or sys.prefix)]
    env = {k: v for k, v in os.environ.items() if k != "VIRTUAL_ENV"}
    env["PATH"] = os.pathsep.join(p for p in env.get("PATH", "").split(os.pathsep) if not any(os.path.realpath(p).startswith(h + os.sep) for h in here))
    with open(folder() / (sid + ".log"), "wb") as log:
        subprocess.Popen(["uv", "run", "-q", "--no-project", "--with", "webcompanion>=1.16.1", "--with", WATCHDOG,
                          "python", "-m", "skills.web_diff.live", sid],
                         stdin=subprocess.DEVNULL, stdout=log, stderr=log, start_new_session=True, env=env, cwd=str(Path.home()))


def claim(sid: str):
    """The one follower of `sid` holds the lock; the one before it is told to stop."""
    f = open(folder() / (sid + ".lock"), "a+")
    for turn in range(100):
        try:
            fcntl.flock(f, fcntl.LOCK_EX | fcntl.LOCK_NB)
            f.seek(0)
            f.truncate()
            f.write(str(os.getpid()))
            f.flush()
            return f
        except BlockingIOError:
            f.seek(0)
            pid = f.read().strip()
            # The lock is held, so the number in it is a live follower's.
            if pid:
                try:
                    os.kill(int(pid), signal.SIGTERM if turn < 30 else signal.SIGKILL)
                except ProcessLookupError:
                    pass
            time.sleep(0.1)
    raise SystemExit("another follower of %s does not stop" % sid)


def wait_for_end(sid: str, changes: queue.SimpleQueue) -> None:
    """Reads the session's stream: an edit made on the page, and the end of the session."""
    while True:
        try:
            with urllib.request.urlopen(wc._base_url(wc.load_config()) + "/s/%s/stream" % sid, timeout=90) as r:
                for line in r:
                    if line.startswith(b"event: session-ended"):
                        return changes.put(None)
                    if line.startswith(b"data:") and b'"__edit__"' in line:
                        changes.put(EDIT)
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return changes.put(None)
        except (OSError, wc.DaemonError):
            pass
        time.sleep(3)  # the daemon restarts


def of_interest(repo: str, paths: set[str]) -> bool:
    """False when git ignores all of them: a build writes thousands."""
    inside = [os.path.relpath(p, repo) for p in paths]
    inside = [p for p in inside if p != "." and not p.startswith("..")]
    if not inside:
        return bool(paths)
    r = subprocess.run(["git", "-C", repo, "check-ignore", "-z", "--stdin"], input="\0".join(inside).encode(), capture_output=True)
    return len([p for p in r.stdout.split(b"\0") if p]) < len(inside)


def batch(changes: queue.SimpleQueue, timeout: float) -> set[str] | None:
    """The paths of one burst of saves; None to stop, an empty set when only time passed."""
    try:
        first = changes.get(timeout=timeout)
    except queue.Empty:
        return set()
    out, until = {first}, time.monotonic() + LONGEST_S
    while None not in out and EDIT not in out and time.monotonic() < until:
        try:
            out.add(changes.get(timeout=QUIET_S))
        except queue.Empty:
            break
        if EDIT in out:
            break
    return None if None in out else out


def write(repo: str, listed, edit: dict) -> dict:
    """Puts an edit on disk when the file still holds what the page showed; else says what it holds now."""
    path = edit.get("path")
    disk = Path(repo, str(path))
    if path not in listed or disk.is_symlink() or not disk.is_file() or not disk.resolve().is_relative_to(Path(repo).resolve()):
        return {"ok": False, "why": "not a file of this diff"}
    now = hashlib.sha256(disk.read_bytes()).hexdigest()
    if now != edit.get("mark"):
        return {"ok": False, "why": "changed", "mark": now}
    data = edit["text"].encode()
    with open(disk, "wb") as f:  # in place: the file keeps its mode, and an editor that has it open sees a save
        f.write(data)
    return {"ok": True, "mark": hashlib.sha256(data).hexdigest()}


def take_edit(sid: str, repo: str, listed) -> None:
    item = wc.get_item(sid, "__edit__", allow_missing=True)
    if not item:
        return
    edit = item["body"]
    wc.delete_item(sid, "__edit__", kind=push.KIND)
    if abs(time.time() - edit.get("at", 0)) > STALE_S:
        return
    try:
        answer = write(repo, listed, edit)
    except (OSError, KeyError, UnicodeError, AttributeError) as e:
        answer = {"ok": False, "why": str(e)}
    wc.put_item(sid, "__saved__", answer | {"nonce": edit.get("nonce")})


def follow(sid: str) -> None:
    from watchdog.events import FileSystemEventHandler
    from watchdog.observers import Observer

    meta = wc.get_item(sid, "__meta__")["body"]
    repo = meta["checkout"]
    changes = queue.SimpleQueue()  # the one queue a signal handler may put into
    dot_git = os.path.join(repo, ".git")
    index = os.path.join(dot_git, "index")

    class Saved(FileSystemEventHandler):
        def on_any_event(self, e):
            if e.event_type in ("opened", "closed", "closed_no_write"):
                return
            for p in (e.src_path, getattr(e, "dest_path", "")):
                # Of git's own files only the index says something: it is written when something is staged.
                if p and p != repo and p != dot_git and (p == index or not p.startswith(dot_git + os.sep)):
                    changes.put(p)

    signal.signal(signal.SIGTERM, lambda *_: changes.put(None))
    observer = Observer()
    observer.schedule(Saved(), repo, recursive=True)
    observer.start()
    threading.Thread(target=wait_for_end, args=(sid, changes), daemon=True).start()

    beat = lambda on=True: wc.put_item(sid, "__live__", {"on": on, "at": int(time.time())})
    page = push.Page(sid)
    show = lambda: page.show(push.collect(repo, meta["base"], push.WORKTREE, page.known), unstaged=push.collect(repo, push.INDEX, push.WORKTREE, page.known))
    show()  # what was saved while this one started
    beat()
    beaten = moved = time.monotonic()
    while time.monotonic() - moved < IDLE_S and os.path.isdir(repo):
        paths = batch(changes, max(0.1, BEAT_S - (time.monotonic() - beaten)))
        if paths is None:
            break
        try:
            if EDIT in paths:
                paths.discard(EDIT)
                take_edit(sid, repo, {path for _, path in page.ids})
            if paths and of_interest(repo, paths):
                show()
                moved = time.monotonic()
            if time.monotonic() - beaten >= BEAT_S:
                beat()
                beaten = time.monotonic()
        except (wc.DaemonError, ValueError, OSError) as e:
            # A file that went while it was read, a git lock, a daemon that restarts: the page is brought up to date again.
            print("%s: %s" % (time.strftime("%H:%M:%S"), e), file=sys.stderr, flush=True)
            time.sleep(1)
            if os.path.isdir(repo):
                changes.put(repo)
    observer.stop()
    try:
        beat(False)
    except wc.DaemonError:
        pass


if __name__ == "__main__":
    held = claim(sys.argv[1])
    follow(sys.argv[1])
