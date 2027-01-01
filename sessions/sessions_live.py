"""The live session list, per account folder.

An account folder is a Claude config folder: `~/.claude` (the default account) or another one named by
`CLAUDE_CONFIG_DIR`. The default account runs with the variable unset, because Claude reads `~/.claude.json` only
then.

Stdlib only, Python 3.9+.
"""
import os

import sessions


def default_account():
    return os.path.join(os.path.expanduser("~"), ".claude")


def account_dir(account):
    """An account folder as an absolute path: `~` expanded, the default account when none is given."""
    return os.path.abspath(os.path.expanduser(account or default_account()))


def is_default_account(account):
    return os.path.realpath(account_dir(account)) == os.path.realpath(default_account())


def account_env(account, base=None):
    """The environment a command for this account runs with: CLAUDE_CONFIG_DIR set to the folder, or removed for
    the default account (with the variable set to `~/.claude`, Claude reads `~/.claude/.claude.json` instead of
    `~/.claude.json`, and its trusted folders differ)."""
    env = dict(os.environ if base is None else base)
    if is_default_account(account):
        env.pop("CLAUDE_CONFIG_DIR", None)
    else:
        env["CLAUDE_CONFIG_DIR"] = account_dir(account)
    return env


def accounts(home=None):
    """Every account folder of this computer: `~/.claude` first, then each `~/.claude-*` folder that holds a
    `settings.json` or a `.claude.json`. Account folders that share one session list give the same sessions, which
    `live` merges by sessionId."""
    home = home or os.path.expanduser("~")
    out = [os.path.join(home, ".claude")]
    for n in sorted(n for n in os.listdir(home) if n.startswith(".claude-")):
        d = os.path.join(home, n)
        if os.path.isdir(d) and any(os.path.isfile(os.path.join(d, f)) for f in ("settings.json", ".claude.json")):
            out.append(d)
    return out


def live(accounts):
    """`claude agents --json` run once per account folder and merged by sessionId -> ({sessionId: entry},
    {account: bool answered}). The list is shared only between account folders whose `jobs` and `sessions` are
    links, so each distinct folder is asked."""
    seen, answered = {}, {}
    for a in accounts:
        got = sessions.agents_list(env=account_env(a))
        answered[a] = got is not None
        for e in got or []:
            sid = e.get("sessionId")
            if sid and sid not in seen:
                seen[sid] = dict(e, account=a)
    return seen, answered
