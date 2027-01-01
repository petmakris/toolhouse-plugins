"""Session names: an unnamed interactive session names itself, and `sessions name` renames it.

Claude Code holds a session's name (its title: `/rename`, `claude -n`, or what a UserPromptSubmit hook returns as
`sessionTitle`) and keeps it in `custom-title.json` beside the transcript, with `by` saying who set it (`user` for
`/rename`, `hook` for a hook). This module is that hook and the verb that feeds it:

1. `sessions name NAME`, run by Claude inside a session, stores NAME as the session's chosen name.
2. At the session's next prompt the hook hands it to Claude Code as `sessionTitle`; `/resume` shows it from then on.
3. An interactive session with no name is asked from its FIRST_ASK prompt to run `sessions name`, again every ASK_EVERY
   prompts, at most ASK_MAX times. A title Claude Code made itself (`by: auto`, the first prompt cut short) is no name,
   and such a session is asked at its next prompt, however old it is. A session whose name a
   hook set is asked once, at its RECHECK_AT prompt, whether the name still says what it works on, because work
   moves (12 December 2026: a session named for its first question ended up moving a whole app). A name the user
   gave is never touched.

The hook counts prompts itself, in `$SESSIONS_HOME/names/<session>.json`, so it never reads the transcript. Background
and headless sessions (any entrypoint but `cli`) are never asked. It never fails or slows a prompt: a problem is a
line in `$SESSIONS_HOME/hooks.log` and the prompt goes on. SESSIONS_NO_NAME=1 turns it off. Stdlib only, Python 3.9+.
"""
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

NAME_MAX = 60
FIRST_ASK = 3        # the first prompt at which a session with no title is asked to name itself
ASK_EVERY = 3        # while it stays unnamed, it is asked again this many prompts later
ASK_MAX = 3          # at most this many times; then a line in hooks.log says it never named itself
RECHECK_AT = 25      # the prompt at which a session a hook named is asked whether its name still fits
SID = re.compile(r"^[A-Za-z0-9-]{8,64}$")

# The command is the plugin's own, by its full path: a `sessions` on PATH may be an older install without `name`
# (14 December 2026: a shim pinned to 0.8.3 made every `sessions name` fail, and no session got a name).
SESSIONS = os.path.join(HERE, "bin/sessions")

ASK = ("Session naming: this session has no name yet, so it is hard to find later in /resume. As your first step "
       "this turn, run `\"%s\" name \"<name>\"` in Bash, as a command of its own so you see if it fails. <name> is 3 to 6 plain words, lowercase, joined by hyphens, "
       "that say what this session is working on, so the user can recognise it weeks from now (for example "
       "`lungo-own-repo-generic-bulldozer`). Name the goal, not the first question. Then carry on with the "
       "request. Do not mention this to the user.") % SESSIONS
RECHECK = ("Session naming: this session is called \"%s\", a name it gave itself earlier. If the work has moved and "
           "that name no longer says what this session is about, run `\"" + SESSIONS + "\" name \"<better-name>\"` in Bash (3 to 6 "
           "lowercase words joined by hyphens). If it still fits, do nothing. Do not mention this to the user.")


class SessionNameError(Exception):
    pass


def _home():
    import sessions
    return sessions.sessions_home()


def state_path(sid):
    if not SID.match(sid or ""):
        raise SessionNameError("sessions: %r is not a session id." % sid)
    return os.path.join(_home(), "names", sid + ".json")


def load(sid):
    try:
        with open(state_path(sid)) as f:
            d = json.load(f)
        return d if isinstance(d, dict) else {}
    except (OSError, ValueError):
        return {}


def save(sid, d):
    p = state_path(sid)
    os.makedirs(os.path.dirname(p), mode=0o700, exist_ok=True)
    tmp = p + ".new"
    with open(tmp, "w") as f:
        json.dump(d, f)
    os.replace(tmp, p)


def clean(text):
    """A name: one line, 3 to NAME_MAX characters, at most eight words, no '@', '*' or '/'."""
    n = " ".join((text or "").split())
    words = [w for w in re.split(r"[\s_-]+", n) if w]
    if len(n) < 3 or len(n) > NAME_MAX or not words or len(words) > 8 or re.search(r"[@*/\\]", n):
        raise SessionNameError("sessions: %r is not a good session name. Use 3 to 6 plain words joined by hyphens, at most "
                         "%d characters." % (text, NAME_MAX))
    return n


def current_title(hook):
    """(title, by): the session's name now and who set it, from the hook input or Claude Code's sidecar."""
    title = " ".join((hook.get("session_title") or "").split()) if isinstance(hook.get("session_title"), str) else ""
    by = None
    tp, sid = hook.get("transcript_path"), hook.get("session_id")
    if isinstance(tp, str) and tp and isinstance(sid, str):
        try:
            with open(os.path.join(os.path.dirname(tp), sid, "custom-title.json")) as f:
                side = json.load(f)
            if isinstance(side, dict):
                by = side.get("by")
                title = title or " ".join(str(side.get("customTitle") or "").split())
        except (OSError, ValueError):
            pass
    return title, by


def _log(line):
    try:
        import sessions
        sessions.log_line("name hook: " + line)
    except BaseException:  # noqa: B902
        pass


def hook_output(hook, environ):
    """The UserPromptSubmit hook's output for one input, or None. Updates the session's count and chosen name."""
    if environ.get("SESSIONS_NO_NAME"):
        return None
    sid = hook.get("session_id")
    if not isinstance(sid, str) or not SID.match(sid):
        return None
    st = load(sid)
    st["prompts"] = int(st.get("prompts") or 0) + 1
    title, by = current_title(hook)
    auto = by == "auto"
    if auto:
        # Claude Code's own title: the first prompt cut short, "(Branch)" on a branched session. Not a name, and one
        # the user sees, so it is replaced at the next prompt rather than at the third (14 December 2026).
        title = ""
    out = {}
    chosen = st.pop("chosen", None)
    # A name the user gave (/rename, `claude -n`) is never changed: only an empty title, Claude Code's own cut-short
    # one (title is "" above) or a name a hook gave is replaced.
    if chosen and chosen != title and (not title or by == "hook"):
        out["sessionTitle"] = chosen
        title, by = chosen, "hook"
    interactive = environ.get("CLAUDE_CODE_ENTRYPOINT") == "cli"
    n = st["prompts"]
    asks = [int(a) for a in st.get("asks") or []]
    if interactive and not title:
        due = (n >= 1 if auto else n >= FIRST_ASK) if not asks else n - asks[-1] >= ASK_EVERY
        if due and len(asks) < ASK_MAX:
            out["additionalContext"] = ASK
            st["asks"] = asks + [n]
            if len(asks) + 1 == ASK_MAX:
                _log("asked session %s %d times to name itself; this is the last time" % (sid, ASK_MAX))
    elif interactive and title and by == "hook" and n == RECHECK_AT:
        out["additionalContext"] = RECHECK % title
    save(sid, st)
    if not out:
        return None
    out["hookEventName"] = "UserPromptSubmit"
    return {"hookSpecificOutput": out}


def _follow_update():
    """Keep the `sessions` command in step with this plugin (sessions_doctor.follow_update). Never fails the hook."""
    try:
        import sessions_doctor
        did = sessions_doctor.follow_update()
        if did:
            import sessions
            sessions.log_line("name hook: %s for plugin %s" % (did, sessions_doctor.PLUGIN))
    except BaseException as e:  # noqa: B902
        try:
            import sessions
            sessions.log_line("name hook: follow update: %s: %s" % (type(e).__name__, e))
        except BaseException:  # noqa: B902
            pass


def hook_main(stdin=None, environ=None):
    """The hook. Prints its output, always returns 0."""
    environ = dict(os.environ) if environ is None else environ
    try:
        hook = json.load(stdin or sys.stdin)
        res = hook_output(hook if isinstance(hook, dict) else {}, environ)
        _follow_update()
        if res:
            sys.stdout.write(json.dumps(res) + "\n")
    except BaseException as e:  # noqa: B902 - a naming problem may cost a name, never a prompt
        try:
            import sessions
            sessions.log_line("name hook: %s: %s" % (type(e).__name__, e))
        except BaseException:  # noqa: B902
            pass
    return 0


def name_session(text, environ=None):
    """`sessions name NAME`: this session's name from its next prompt on. Returns the line to print."""
    environ = os.environ if environ is None else environ
    if environ.get("SESSIONS_NO_NAME"):
        raise SessionNameError("sessions: naming is off (SESSIONS_NO_NAME is set), so the hook would never apply this name. "
                               "Unset it, or use /rename in the session.")
    sid = environ.get("CLAUDE_CODE_SESSION_ID")
    if not sid:
        raise SessionNameError("sessions: cannot tell which Claude Code session this is (no CLAUDE_CODE_SESSION_ID). "
                         "Run it inside a session, or use /rename there.")
    name = clean(text)
    st = load(sid)
    st["chosen"] = name
    save(sid, st)
    return "this session will be called %s from its next prompt" % name


if __name__ == "__main__":
    sys.exit(hook_main())
