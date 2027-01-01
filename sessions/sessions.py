#!/usr/bin/env python3
"""sessions: the Claude Code sessions of this computer, their names, and stepping into one.

- `sessions sessions`: the live list, what `claude agents --json` returns (run once per account folder in use).
- `sessions open TARGET`: a Ghostty tab running `claude attach <exact id>` (sessions_tab.py).
- `sessions name WORDS`: name this session (sessions_name.py). `sessions stop ID`, `sessions tail ID`, and `sessions ui`, the local page (sessions_page.py).
- `sessions profile ls|show|set`: which launch profile each folder's new sessions get (sessions_profiles.py).
- `sessions doctor` and `sessions install`: is this computer ready, and make it so (sessions_doctor.py).

It knows no other computer. The design is docs/sessions.md. Stdlib only, Python 3.9+. State: $SESSIONS_HOME
(default ~/.claude/sessions-tool), made 0700.
Run `sessions --help`.
"""
import argparse
import io
import json
import os
import shutil
import subprocess
import sys
import time

# ---------------------------------------------------------------- paths


def sessions_home():
    return os.environ.get("SESSIONS_HOME") or os.path.join(os.path.expanduser("~"), ".claude", "sessions-tool")


class SessionsError(Exception):
    """A refusal with one line for stderr. `code` 1 is refused, 2 is bad arguments."""

    def __init__(self, msg, code=1):
        Exception.__init__(self, msg)
        self.code = code


def private_file(path):
    """When `path` exists and is readable by others, make it 0600."""
    try:
        if os.stat(path).st_mode & 0o077:
            os.chmod(path, 0o600)
    except OSError:
        pass


def private_home():
    """$SESSIONS_HOME, created 0700 (a looser existing one is tightened, and so are its files): it holds the page's
    token and its logs."""
    home = sessions_home()
    os.makedirs(home, mode=0o700, exist_ok=True)
    try:
        if os.stat(home).st_mode & 0o077:
            os.chmod(home, 0o700)
    except OSError:
        pass
    for name in ("ui.json", "hooks.log"):
        private_file(os.path.join(home, name))
    return home


def log_line(text):
    """One line appended to $SESSIONS_HOME/hooks.log (created 0600). Never raises."""
    try:
        path = os.path.join(private_home(), "hooks.log")
        fd = os.open(path, os.O_WRONLY | os.O_APPEND | os.O_CREAT, 0o600)
        with os.fdopen(fd, "a") as f:
            f.write("%s %s\n" % (time.strftime("%Y-%m-%d %H:%M:%S"), text))
        private_file(path)
    except OSError:
        pass


# ---------------------------------------------------------------- claude
#
# Only documented commands: `agents --json`, `stop`, `rm`, `attach`, `--bg`, `--name`, `--settings`,
# `--permission-mode`. Nothing under the account folders' jobs, daemon or sessions is read.

def claude_bin():
    """SESSIONS_CLAUDE_BIN, else `claude` on PATH, else ~/.local/bin/claude: a service runs without a login shell, and
    its PATH often lacks the folder the installer puts `claude` in."""
    if os.environ.get("SESSIONS_CLAUDE_BIN"):
        return os.environ["SESSIONS_CLAUDE_BIN"]
    if shutil.which("claude"):
        return "claude"
    local = os.path.join(os.path.expanduser("~"), ".local", "bin", "claude")
    return local if os.access(local, os.X_OK) else "claude"


def agents_list(env=None):
    """`claude agents --json` as a list of dicts, or None when it cannot be run or does not answer a list. `env` is
    the environment to run it in (an account's CLAUDE_CONFIG_DIR)."""
    try:
        r = subprocess.run([claude_bin(), "agents", "--json"], capture_output=True, text=True, timeout=20, env=env)
        data = json.loads(r.stdout)
    except (OSError, subprocess.SubprocessError, ValueError):
        return None
    if r.returncode != 0 or not isinstance(data, list):
        return None
    return [a for a in data if isinstance(a, dict)]


# ---------------------------------------------------------------- tmux (where an interactive session runs)

TMUX_PLACES = ("/opt/homebrew/bin/tmux", "/usr/local/bin/tmux", "/usr/bin/tmux")


def tmux_bin():
    """SESSIONS_TMUX, else tmux on PATH, else where Homebrew and the system put it."""
    if os.environ.get("SESSIONS_TMUX"):
        return os.environ["SESSIONS_TMUX"]
    return shutil.which("tmux") or next((p for p in TMUX_PLACES if os.access(p, os.X_OK)), "tmux")


def tmux_socket():
    return os.environ.get("SESSIONS_TMUX_SOCKET") or "claude"


def parse_panes(text):
    """`tmux list-panes -a -F '#{pane_pid} #{session_name}'` -> {pane pid: session name}."""
    out = {}
    for line in (text or "").splitlines():
        parts = line.strip().split(" ", 1)
        if len(parts) == 2 and parts[0].isdigit():
            out[int(parts[0])] = parts[1]
    return out


def parse_parents(text):
    """`ps -A -o pid=,ppid=` -> {pid: parent pid}."""
    out = {}
    for line in (text or "").splitlines():
        parts = line.split()
        if len(parts) == 2 and parts[0].isdigit() and parts[1].isdigit():
            out[int(parts[0])] = int(parts[1])
    return out


def pane_of(pid, panes, parents):
    """The tmux session a process runs in: its pid or the nearest parent that is a pane's pid, else None."""
    seen = set()
    p = pid
    while isinstance(p, int) and p > 1 and p not in seen and len(seen) < 64:
        if p in panes:
            return panes[p]
        seen.add(p)
        p = parents.get(p)
    return None


def tmux_panes():
    """({pane pid: tmux session} of the claude tmux server, whether that server answered)."""
    try:
        r = subprocess.run([tmux_bin(), "-L", tmux_socket(), "list-panes", "-a", "-F", "#{pane_pid} #{session_name}"],
                           capture_output=True, text=True, timeout=5, stdin=subprocess.DEVNULL)
    except (OSError, subprocess.SubprocessError):
        return {}, False
    return (parse_panes(r.stdout), True) if r.returncode == 0 else ({}, False)


def process_parents():
    try:
        r = subprocess.run([os.environ.get("SESSIONS_PS") or "ps", "-A", "-o", "pid=,ppid="], capture_output=True,
                           text=True, timeout=5, stdin=subprocess.DEVNULL)
    except (OSError, subprocess.SubprocessError):
        return {}
    return parse_parents(r.stdout)


# ---------------------------------------------------------------- sessions

KIND_WORDS = {"background": "bg", "bg": "bg", "interactive": "cli"}


def sessions_rows():
    """The live sessions of this computer: `claude agents --json` for every account folder (sessions_live.accounts). -> [{id, sessionId, name,
    kind, state, where, cwd, pid, startedAt}], newest first. Raises SessionsError when no list answered."""
    import sessions_live as fl
    agents, answered = fl.live(fl.accounts())
    if not any(answered.values()):
        raise SessionsError("sessions: cannot read the session list (`claude agents --json` did not answer).")
    interactive = [e for e in agents.values() if e.get("pid") and e.get("kind") not in ("background", "bg")]
    panes, parents = ({}, {})
    if interactive:
        panes, _ = tmux_panes()
        parents = process_parents() if panes else {}
    rows = []
    for e in agents.values():
        kind = KIND_WORDS.get(str(e.get("kind") or ""), str(e.get("kind") or ""))
        where = "bg" if kind == "bg" else ("tmux" if panes and e.get("pid") and pane_of(int(e["pid"]), panes, parents)
                                           else "terminal")
        rows.append({"id": e.get("id") or str(e.get("sessionId") or "")[:8], "sessionId": e.get("sessionId"),
                     "name": e.get("name") or "", "kind": kind, "state": e.get("state") or e.get("status") or "",
                     "where": where, "cwd": e.get("cwd") or "",
                     "pid": e.get("pid"), "startedAt": e.get("startedAt")})
    rows.sort(key=lambda r: r.get("startedAt") or 0, reverse=True)
    return rows


def stop_target(target):
    """`claude stop <id>` for a background session (TARGET is an 8-hex id). An interactive
    session is the person's own window: refused. -> {stopped, id, label}."""
    import sessions_live as fl
    import sessions_tab
    s = sessions_tab.resolve(target)
    if s["kind"] not in ("background", "bg"):
        raise SessionsError("sessions: %s is an interactive session; it is never stopped from here." % s["label"])
    try:
        r = subprocess.run([claude_bin(), "stop", s["id"]], capture_output=True, text=True, timeout=60,
                           env=fl.account_env(s["account"]))
    except (OSError, subprocess.SubprocessError) as e:
        raise SessionsError("sessions: claude stop %s failed: %s" % (s["id"], e))
    if r.returncode != 0:
        raise SessionsError("sessions: claude stop %s failed: %s" % (s["id"], (r.stderr or r.stdout).strip()[:200]))
    return {"stopped": True, "id": s["id"], "label": s["label"]}


# ---------------------------------------------------------------- output

def stdout_gone():
    """Stdout's reader went away (`sessions sessions --json | head`): point stdout at /dev/null, so neither the rest
    of the output nor the flush at exit raises again."""
    try:
        os.dup2(os.open(os.devnull, os.O_WRONLY), sys.stdout.fileno())
    except (OSError, ValueError, io.UnsupportedOperation):
        pass


def emit(text):
    """print(text), quietly ending when the reader of stdout has gone (`| head`)."""
    try:
        print(text)
        sys.stdout.flush()
    except BrokenPipeError:
        stdout_gone()


def sessions_text(rows):
    if not rows:
        return "no sessions"
    return "\n".join("%-8s %-4s %-8s %-8s %-36s %s" % (
        r["id"], r["kind"], r["state"] or "-", r["where"],
        r["name"][:36], r["cwd"]) for r in rows)


# ---------------------------------------------------------------- cli

PUBLIC = "{sessions,open,stop,name,tail,ui,profile,doctor,install}"  # every verb; `sessions --help` lists them all


def tail_cmd(a):
    import sessions_tail
    import sessions_tab
    s = sessions_tab.resolve(a.target)
    sid, account = s["sessionId"], s["account"]
    path = sessions_tail.find_transcript(sid, account)
    if not path:
        raise SessionsError("sessions: no transcript for %s." % a.target)
    turns = sessions_tail.turns(path, max(1, a.turns))
    if a.json:
        emit(json.dumps({"sessionId": sid, "transcript": path, "turns": turns}, indent=2))
    else:
        emit("\n\n".join("%s %s\n%s" % ("you" if t["role"] == "user" else "claude",
                                        time.strftime("%H:%M", time.localtime(t["at"])) if t["at"] else "",
                                        t["text"]) for t in turns) or "no turns")
    return 0


def parser():
    p = argparse.ArgumentParser(prog="sessions", description="The Claude Code sessions of this computer: the live "
                                "list, session names, and stepping into a session in a Ghostty tab.",
                                epilog="TARGET is an exact 8-hex id. Exit codes: 0 done, 1 refused "
                                       "(one line on stderr), 2 bad arguments.")
    sub = p.add_subparsers(dest="cmd", required=True, metavar=PUBLIC)
    s = sub.add_parser("sessions", help="the live sessions of this computer")
    s.add_argument("--json", action="store_true")
    o = sub.add_parser("open", help="step into a session in a Ghostty tab (claude attach <exact id>)")
    o.add_argument("target")
    o.add_argument("--print", action="store_true", help="print the command line, open nothing")
    sub.add_parser("stop", help="claude stop a background session; an interactive one is refused").add_argument("target")
    sub.add_parser("name", help="name this session (run inside it); Claude Code shows the name from the next prompt").add_argument("words", nargs="+")
    t = sub.add_parser("tail", help="the last turns of a session's transcript")
    t.add_argument("target")
    t.add_argument("--turns", type=int, default=3)
    t.add_argument("--json", action="store_true")
    u = sub.add_parser("ui", help="serve this computer's page on loopback, or print its sign-in link (`ui url`)")
    u.add_argument("what", nargs="?", choices=["url"])
    u.add_argument("--port", type=int)
    u.add_argument("--host")
    pr = sub.add_parser("profile", help="which launch profile a folder's new sessions get").add_subparsers(dest="profile_cmd", required=True)
    pr.add_parser("ls", help="every folder sessions ran in, with its profile").add_argument("--json", action="store_true")
    s = pr.add_parser("show", help="a folder's profile and what it keeps")
    s.add_argument("folder", nargs="?")
    s.add_argument("--json", action="store_true")
    s = pr.add_parser("set", help="set a folder's profile, or `inherit`")
    s.add_argument("folder")
    s.add_argument("name")
    sub.add_parser("doctor", help="check this computer is ready for sessions; changes nothing")
    sub.add_parser("install", help="put `sessions` on a plain terminal's PATH and fix what doctor marks fix")
    return p


def main(argv=None):
    os.umask(0o077)  # anything this command creates is private to the user
    argv = sys.argv[1:] if argv is None else list(argv)
    a = parser().parse_args(argv)
    try:
        if a.cmd == "sessions":
            rows = sessions_rows()
            emit(json.dumps(rows, indent=2) if a.json else sessions_text(rows))
        elif a.cmd == "open":
            import sessions_tab
            res = sessions_tab.open(a.target, print_only=a.print)
            emit(res["command"] if res["action"] == "printed" else "%s %s" % (res["action"], res["label"]))
        elif a.cmd == "stop":
            res = stop_target(a.target)
            emit("stopped %s (%s)" % (res["label"], res["id"]))
        elif a.cmd == "tail":
            return tail_cmd(a)
        elif a.cmd == "name":
            import sessions_name
            try:
                emit(sessions_name.name_session(" ".join(a.words)))
            except sessions_name.SessionNameError as e:
                raise SessionsError(str(e))
        elif a.cmd == "ui":
            import sessions_page
            sessions_page.verb(a.what, a.port, a.host)
        elif a.cmd == "profile":
            import sessions_page
            sessions_page.profile_cmd(a.profile_cmd, getattr(a, "folder", None), getattr(a, "name", None),
                                   getattr(a, "json", False))
        elif a.cmd in ("doctor", "install"):
            import sessions_doctor
            return sessions_doctor.run(fix=a.cmd == "install")
    except SessionsError as e:
        print(e, file=sys.stderr)
        return e.code
    return 0


if __name__ == "__main__":
    sys.modules.setdefault("sessions", sys.modules[__name__])  # the modules that `import sessions` get this one
    code = main()
    try:
        sys.stdout.flush()
    except BrokenPipeError:
        stdout_gone()
    sys.exit(code)
