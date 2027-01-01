"""Step in: open a session of this computer in a Ghostty tab running `claude attach <exact id>`.

1. Resolve. A target is an exact 8-hex id. `claude agents --json` gives the session id, the folder, the exact id and
   the kind. A name is never passed to `attach` (it accepts a name prefix, which can pick the wrong session).
2. Dedupe. One osascript lists every Ghostty terminal's tty; `ps -t <tty> -o command=` is searched for
   `claude attach <id>`. On a match that tab is selected and focused.
3. Open. Otherwise a new tab (a new window when none is open) whose command is the absolute path of claude (a
   scripted tab has no PATH) with `attach <id>`, started in the session's folder with CLAUDE_CONFIG_DIR set to its
   account, then named after the session.

`attach` adds a viewer: the background process stays the only writer, and sessions never runs `--resume` on a listed
session. Measured on Ghostty 1.4 (docs/sessions.md, gate G2).

Stdlib only, Python 3.9+.
"""
import os
import re
import shlex
import shutil
import subprocess
import sys

import sessions
import sessions_live as fl
from sessions import SessionsError

ID_RE = re.compile(r"^[0-9a-f]{8}$")
GHOSTTY_APP = "/Applications/Ghostty.app"

# Every terminal of every Ghostty window: "<window index>\t<tab index>\t<tty>" per line. The separator is bound before
# the tell block: inside it the word `tab` is Ghostty's tab class, and the list came back as "1tab2tab/dev/ttys021",
# which matched no terminal, so every `sessions open` opened a new tab (seen on Ghostty 1.4, 9 December 2026).
LIST_SCRIPT = """
on run argv
  set out to ""
  set sep to character id 9
  tell application "Ghostty"
    set wi to 0
    repeat with w in windows
      set wi to wi + 1
      set ti to 0
      repeat with t in tabs of w
        set ti to ti + 1
        repeat with term in terminals of t
          set out to out & wi & sep & ti & sep & (tty of term) & linefeed
        end repeat
      end repeat
    end repeat
  end tell
  return out
end run
"""

FOCUS_SCRIPT = """
on run argv
  set wi to (item 1 of argv) as integer
  set ti to (item 2 of argv) as integer
  tell application "Ghostty"
    set w to window wi
    set t to tab ti of w
    select tab t
    focus (focused terminal of t)
    activate window w
  end tell
  return "focused"
end run
"""

OPEN_SCRIPT = """
on run argv
  tell application "Ghostty"
    set cfg to new surface configuration
    set command of cfg to (item 1 of argv)
    set initial working directory of cfg to (item 2 of argv)
    if (item 3 of argv) is not "" then set environment variables of cfg to {item 3 of argv}
    if (count of windows) is 0 then
      set w to new window with configuration cfg
      set t to selected tab of w
    else
      set t to new tab in front window with configuration cfg
    end if
    set name override of t to (item 4 of argv)
    return tty of (focused terminal of t)
  end tell
end run
"""


def osascript():
    return os.environ.get("SESSIONS_OSASCRIPT") or "osascript"


def platform():
    return os.environ.get("SESSIONS_PLATFORM") or sys.platform


def has_ghostty():
    if os.environ.get("SESSIONS_OSASCRIPT"):
        return True
    return platform() == "darwin" and os.path.isdir(GHOSTTY_APP) and shutil.which("osascript") is not None


def run_script(script, *args):
    try:
        r = subprocess.run([osascript(), "-", *args], input=script, capture_output=True, text=True, timeout=20)
    except (OSError, subprocess.SubprocessError) as e:
        raise SessionsError("sessions: osascript failed: %s" % e)
    if r.returncode != 0:
        raise SessionsError("sessions: Ghostty did not answer: %s" % ((r.stderr or r.stdout).strip()[:200] or "exit %d"
                                                               % r.returncode))
    return r.stdout


def claude_path():
    """The absolute path of claude: a tab started by a script has no PATH to find it by."""
    b = sessions.claude_bin()
    if os.path.isabs(b):
        return b
    found = shutil.which(b)
    if found:
        return os.path.abspath(found)
    return os.path.join(os.path.expanduser("~"), ".local", "bin", "claude")


def ps(args):
    try:
        r = subprocess.run([os.environ.get("SESSIONS_PS") or "ps"] + args, capture_output=True, text=True, timeout=5,
                           stdin=subprocess.DEVNULL)
    except (OSError, subprocess.SubprocessError):
        return ""
    return r.stdout if r.returncode == 0 else ""


# ---------------------------------------------------------------- resolve

def resolve(target):
    """-> {id, sessionId, kind, pid, folder, account, default_account, label}. Raises SessionsError (exit 1) with one
    line when the session cannot be opened, and SessionsError (exit 2) for a target that is not an 8-hex id."""
    if not isinstance(target, str) or not ID_RE.match(target):
        raise SessionsError("sessions: %r is not a target: give an exact 8-hex id." % (target,), 2)
    agents, answered = fl.live(fl.accounts())
    if not any(answered.values()):
        raise SessionsError("sessions: cannot read the session list (`claude agents --json` did not answer).")
    # the id `sessions sessions` shows: the row's own id, else the first 8 characters of its sessionId
    shown = [e for e in agents.values() if e.get("pid") and (e.get("id") or str(e.get("sessionId") or "")[:8]) == target]
    if len(shown) > 1:
        raise SessionsError("sessions: more than one running session shows the id %s." % target)
    entry = shown[0] if shown else None
    if entry is None or not entry.get("pid"):
        raise SessionsError("sessions: no running session %s on this computer." % target)
    account = entry.get("account")
    return {"id": entry.get("id") or str(entry.get("sessionId") or "")[:8], "sessionId": entry.get("sessionId"),
            "kind": entry.get("kind"), "pid": entry.get("pid"),
            "folder": entry.get("cwd") or os.path.expanduser("~"),
            "account": fl.account_dir(account), "default_account": fl.is_default_account(account),
            "label": entry.get("name") or target}


def command_line(s):
    """The line that steps in by hand: `cd F && CLAUDE_CONFIG_DIR=A /abs/claude attach <id>`."""
    env = "" if s["default_account"] else "CLAUDE_CONFIG_DIR=%s " % shlex.quote(s["account"])
    return "cd %s && %s%s attach %s" % (shlex.quote(s["folder"]), env, shlex.quote(claude_path()), s["id"])


# ---------------------------------------------------------------- Ghostty

def terminals():
    """[(window index, tab index, tty)] of every Ghostty terminal."""
    out = []
    for line in run_script(LIST_SCRIPT).splitlines():
        parts = line.split("\t")
        if len(parts) == 3 and parts[0].isdigit() and parts[1].isdigit() and parts[2].strip():
            out.append((int(parts[0]), int(parts[1]), parts[2].strip()))
    return out


def tab_running(needle):
    """The (window, tab) of the Ghostty terminal whose tty runs a command holding `needle`, or None."""
    for wi, ti, tty in terminals():
        if needle(ps(["-t", os.path.basename(tty), "-o", "command="])):
            return wi, ti
    return None


def attached(sid8):
    pat = re.compile(r"(^|[\s/])claude attach %s(\s|$)" % re.escape(sid8), re.M)
    return lambda text: bool(pat.search(text or ""))


def tty_of(pid):
    t = ps(["-o", "tty=", "-p", str(pid)]).strip()
    return t if t and t not in ("?", "??") else None


def tmux_line(pid):
    """`tmux -L claude attach -t <session>` when the pid runs in the claude tmux server, else None."""
    panes, _ = sessions.tmux_panes()
    if not panes:
        return None
    sess = sessions.pane_of(int(pid), panes, sessions.process_parents())
    return "tmux -L %s attach -t %s" % (sessions.tmux_socket(), shlex.quote(sess)) if sess else None


# ---------------------------------------------------------------- open

def open(target, print_only=False):  # noqa: A001 - the verb is `sessions open`
    """Step into `target`. -> {action: focused|opened|printed, command, id, label}. Raises SessionsError when it cannot
    (an interactive session not in a Ghostty tab, not running, the list did not answer)."""
    s = resolve(target)
    line = command_line(s)
    base = {"id": s["id"], "label": s["label"], "command": line}
    if s["kind"] not in ("background", "bg"):
        if has_ghostty() and not print_only:
            tty = tty_of(s["pid"])
            hit = None
            if tty:
                hit = next(((wi, ti) for wi, ti, t in terminals() if os.path.basename(t) == tty), None)
            if hit:
                run_script(FOCUS_SCRIPT, str(hit[0]), str(hit[1]))
                return dict(base, action="focused", command="")
        tm = tmux_line(s["pid"])
        if tm:
            raise SessionsError("sessions: %s is an interactive session in tmux: %s" % (s["label"], tm))
        raise SessionsError("sessions: %s is an interactive session open in another terminal (pid %s)." % (s["label"], s["pid"]))
    if print_only or not has_ghostty():
        return dict(base, action="printed")
    hit = tab_running(attached(s["id"]))
    if hit:
        run_script(FOCUS_SCRIPT, str(hit[0]), str(hit[1]))
        return dict(base, action="focused")
    env = "" if s["default_account"] else "CLAUDE_CONFIG_DIR=%s" % s["account"]
    tty = run_script(OPEN_SCRIPT, "%s attach %s" % (shlex.quote(claude_path()), s["id"]), s["folder"], env, s["label"]).strip()
    return dict(base, action="opened", tty=tty)
