"""Fixtures for the sessions tests: one computer with a fake `claude` and fake transcripts.

The fake `claude` (SESSIONS_CLAUDE_BIN) answers the documented commands sessions uses:
- `agents --json`: the entries of $STUB_DIR/agents.json, plus every session a `--bg` call started that `stop` has
  not ended. With CLAUDE_CONFIG_DIR set to a folder whose `agents.<folder name>.json` exists in $STUB_DIR, that file
  is listed instead (an account folder that is not linked to the others). STUB_AGENTS_BROKEN answers no JSON.
- `stop ID`, `rm ID`, `attach ID`.
Every call but `agents` is logged to $STUB_DIR/calls.jsonl with its argv, cwd and CLAUDE_CONFIG_DIR.

Nothing here reads the real ~/.claude: HOME, CLAUDE_CONFIG_DIR and SESSIONS_HOME point into a temp folder.
"""
import json
import os
import stat
import sys
import tempfile
import time

import pytest

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
sys.path.insert(0, ROOT)
import sessions  # noqa: E402
import sessions_page  # noqa: E402,F401

CLAUDE_STUB = """#!%s
import json, os, sys, time
a = sys.argv[1:]
d = os.environ["STUB_DIR"]


def load(name, default):
    try:
        return json.load(open(os.path.join(d, name)))
    except (OSError, ValueError):
        return default


def save(name, data):
    json.dump(data, open(os.path.join(d, name), "w"))


cfg = os.environ.get("CLAUDE_CONFIG_DIR")
if a[:1] == ["agents"]:
    if os.environ.get("STUB_AGENTS_BROKEN"):
        print("not json")
        sys.exit(0)
    own = os.path.join(d, "agents.%%s.json" %% os.path.basename(cfg)) if cfg else None
    if own and os.path.exists(own):
        print(json.dumps(load(os.path.basename(own), [])))
        sys.exit(0)
    stopped = load("stopped.json", [])
    print(json.dumps([e for e in load("agents.json", []) if e.get("id") not in stopped]))
    sys.exit(0)
with open(os.path.join(d, "calls.jsonl"), "a") as f:
    f.write(json.dumps({"argv": a, "cwd": os.getcwd(), "config_dir": cfg}) + "\\n")
if a[:1] == ["stop"]:
    save("stopped.json", load("stopped.json", []) + [a[1]])
    print("stopped " + a[1])
elif a[:1] == ["attach"]:
    print("attached " + a[1])
else:
    sys.stderr.write("unknown command\\n")
    sys.exit(2)
"""


def install_claude_stub(world):
    """Put the fake `claude` in place as SESSIONS_CLAUDE_BIN; -> the folder STUB_DIR points at."""
    d = os.path.join(world.base, "claude-stub")
    os.makedirs(d, exist_ok=True)
    path = os.path.join(d, "claude")
    with open(path, "w") as f:
        f.write(CLAUDE_STUB % sys.executable)
    os.chmod(path, os.stat(path).st_mode | stat.S_IXUSR)
    world.mp.setenv("SESSIONS_CLAUDE_BIN", path)
    world.mp.setenv("STUB_DIR", d)
    world.mp.delenv("STUB_AGENTS_BROKEN", raising=False)
    return d


class World:
    def __init__(self, base, monkeypatch, capsys):
        self.base, self.mp, self.capsys = base, monkeypatch, capsys
        self.home = os.path.join(base, "userhome")
        os.makedirs(os.path.join(self.home, ".claude", "projects"))
        monkeypatch.setenv("SESSIONS_HOME", os.path.join(base, "home"))
        monkeypatch.setenv("SESSIONS_SHARED_TOKEN_FILE", os.path.join(base, "shared-token"))  # never the owner's
        monkeypatch.setenv("HOME", self.home)
        monkeypatch.delenv("CLAUDE_CONFIG_DIR", raising=False)
        for k in ("CLAUDE_CODE_SESSION_ID", "SESSIONS_OSASCRIPT", "SESSIONS_PLATFORM", "SESSIONS_PS", "SESSIONS_TMUX"):
            monkeypatch.delenv(k, raising=False)
        monkeypatch.setenv("SESSIONS_TMUX", os.path.join(base, "no-tmux"))
        self.stub_dir = install_claude_stub(self)

    @property
    def sessions_home(self):
        return os.environ["SESSIONS_HOME"]

    def account(self, name, trusted=(), linked=True):
        """An account folder `~/.claude-<name>` whose .claude.json trusts the folders in `trusted`. linked=False
        gives it a session list of its own (agents.<folder>.json, empty until a test writes it)."""
        d = os.path.join(self.home, ".claude-" + name)
        os.makedirs(os.path.join(d, "projects"), exist_ok=True)
        with open(os.path.join(d, ".claude.json"), "w") as f:
            json.dump({"projects": {os.path.realpath(t): {"hasTrustDialogAccepted": True} for t in trusted}}, f)
        if not linked:
            self.agents_for(name, [])
        return d

    def trust_default(self, *folders):
        with open(os.path.join(self.home, ".claude.json"), "w") as f:
            json.dump({"projects": {os.path.realpath(t): {"hasTrustDialogAccepted": True} for t in folders}}, f)

    def folder(self, name):
        p = os.path.join(self.base, "work", name)
        os.makedirs(p, exist_ok=True)
        return p

    def agents(self, *entries):
        with open(os.path.join(self.stub_dir, "agents.json"), "w") as f:
            json.dump(list(entries), f)

    def agents_for(self, account_name, entries):
        with open(os.path.join(self.stub_dir, "agents..claude-%s.json" % account_name), "w") as f:
            json.dump(list(entries), f)

    def calls(self):
        try:
            return [json.loads(x) for x in open(os.path.join(self.stub_dir, "calls.jsonl"))]
        except OSError:
            return []

    def run(self, *argv):
        """`sessions <argv>` in this process -> (code, stdout, stderr)."""
        self.capsys.readouterr()
        try:
            code = sessions.main(list(argv))
        except SystemExit as e:  # argparse
            code = e.code
        out = self.capsys.readouterr()
        return code, out.out, out.err

    def close(self):
        pass


@pytest.fixture
def world(monkeypatch, capsys):
    base = tempfile.mkdtemp(prefix="fl", dir="/tmp")  # short: unix socket paths are limited to ~100 bytes
    w = World(base, monkeypatch, capsys)
    yield w
    w.close()
    import shutil
    shutil.rmtree(base, ignore_errors=True)


# ---------------------------------------------------------------- transcripts

def ts(t):
    return time.strftime("%Y-%m-%dT%H:%M:%S.000Z", time.gmtime(t))


def said(text, at, branch="main"):
    return {"type": "assistant", "timestamp": ts(at), "gitBranch": branch,
            "message": {"role": "assistant", "content": [{"type": "text", "text": text}]}}


def prompt(text, at, branch="main"):
    return {"type": "user", "timestamp": ts(at), "gitBranch": branch, "message": {"role": "user", "content": text}}


def write_transcript(path, recs, append=False):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "a" if append else "w") as f:
        for r in recs:
            f.write(json.dumps(r) + "\n")
    return path
