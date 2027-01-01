"""sessions page: this computer's page, served on loopback (`sessions ui`; `sessions ui url` prints the sign-in link).

One page, four views (ui/index.html, app.js, app.css; skills.js, accounts.js and grid.js): the live Sessions
list, Profiles, Compare logins and Skills, for this computer only. Routes, exactly:
  GET  /api/sessions          the live list (`sessions sessions --json` rows)
  GET  /api/profiles          sessions_profiles.read_config: each folder's launch profile, what each profile keeps
  GET  /api/skills            sessions_skills.scan under one machine node, with the last undoable change
  GET  /api/accounts/last     the last /api/accounts answer, from disk at once ({"none": true} before the first)
  GET  /api/accounts          sessions_accounts.compare: plugins, MCP servers and skills of every account side by side
  GET  /api/start             sessions_start.build: what every start command and profile gives, joined (?refresh=1)
  POST /api/open              {id}                           -> sessions_tab.open(id)
  POST /api/stop              {id}                           -> `sessions stop <id>`
  POST /api/profiles/folder   {folder, profile}              -> sessions_profiles.set_folder_profile
  POST /api/profiles/save     {name, ...}                    -> sessions_profiles.save_profile
  POST /api/skills/op         {op: preview|apply|undo|commit|file, ...} -> sessions_skills_ctl.run
  POST /api/accounts/save     {changes: [hide|show|remove|addback]} -> sessions_cleanup.save
  /, /login and the static files.
No route names another computer, and no body carries a command: a write names a session and
the server builds the call itself (argument lists, never a shell). The token, cookie, Host, Origin and
Sec-Fetch-Site guards are the ones the page always had. The page reads on open, on focus and after an action.

Data comes from core's modules: sessions (sessions_rows, stop_target), sessions_tab (open). With
SESSIONS_PAGE_FIXTURES=<folder> (tests and tools/sessions_ui_e2e.py) it reads sessions.json, profiles.json,
start.json (the start commands a machine keeps in profiles.json), accounts.json and skills.json there and
records each write in writes.json instead of acting. Its Skills ops answer in the shapes sessions_skills_ctl gives and
keep the last saved change in skills_state.json, so a save, Undo and Commit can be walked. Stdlib only.
"""
import difflib
import hashlib
import hmac
import json
import os
import secrets
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

import sessions
import sessions_gate
from sessions import SessionsError, sessions_home, log_line


UI_PORT = 8797
UI_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "ui")
TYPES = {".html": "text/html; charset=utf-8", ".css": "text/css; charset=utf-8",
         ".js": "text/javascript; charset=utf-8", ".svg": "image/svg+xml",
         ".webp": "image/webp"}
PAGE_POSTS = ("/api/open", "/api/stop", "/api/profiles/folder", "/api/profiles/save",
              "/api/skills/op", "/api/accounts/save")
FIXTURES_ENV = "SESSIONS_PAGE_FIXTURES"
START_TTL = 600  # seconds the logins' plugins and MCP servers are kept for /api/start
START_LOCK = threading.Lock()
ACCOUNTS_LAST = "accounts-last.json"  # the last reading of the logins, in the sessions home


def ui_settings(port=None, host=None):
    try:
        with open(os.path.join(sessions_home(), "ui.json")) as f:
            conf = json.load(f)
    except (OSError, ValueError):
        conf = {}
    conf = conf if isinstance(conf, dict) else {}
    return (port if port is not None else int(conf.get("port") or UI_PORT),
            host or conf.get("host") or "127.0.0.1")


LOOPBACK = ("127.0.0.1", "::1", "localhost")
POST_MAX = 65536
SKILLS_POST_MAX = 1024 * 1024   # a skill file the page edits is sent whole (up to 256 KB), more than once
COOKIE = "sessions_ui"


def ui_conf():
    try:
        with open(os.path.join(sessions_home(), "ui.json")) as f:
            conf = json.load(f)
    except (OSError, ValueError):
        return {}
    return conf if isinstance(conf, dict) else {}


def shared_token():
    """The owner's one password for all their own services: the first line of ~/.config/shared-token
    (SESSIONS_SHARED_TOKEN_FILE moves it), or "" when there is none."""
    path = os.path.expanduser(os.environ.get("SESSIONS_SHARED_TOKEN_FILE") or "~/.config/shared-token")
    try:
        with open(path, encoding="utf-8") as f:
            return f.readline().strip()
    except (OSError, UnicodeDecodeError):
        return ""


def ui_token():
    """The page's secret: `token` in $SESSIONS_HOME/ui.json when set, else the shared password (see
    shared_token), else one made on first use with secrets.token_urlsafe and written 0600 into ui.json,
    keeping its other keys (port, host, hosts)."""
    conf = ui_conf()
    tok = conf.get("token")
    if isinstance(tok, str) and len(tok) >= 20:
        return tok
    shared = shared_token()
    if shared:
        return shared
    conf["token"] = secrets.token_urlsafe(32)
    path = os.path.join(sessions.private_home(), "ui.json")
    tmp = "%s.%d.tmp" % (path, os.getpid())
    fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w") as f:
        json.dump(conf, f, indent=2)
        f.write("\n")
    os.replace(tmp, path)
    return conf["token"]


def sign_in_page(wrong):
    """The page's own sign-in form, shown at / until the browser holds the cookie. It posts the password
    to /login, which sets the same cookie the `sessions ui url` link does. `wrong` is True after a wrong
    password and "link" after a sign-in link that is wrong or has expired."""
    note = ""
    if wrong == "link":
        note = '<p class="bad">That sign-in link is wrong or has expired. Sign in with the password, or run `sessions ui url` for a fresh link.</p>'
    elif wrong:
        note = '<p class="bad">That password is not right.</p>'
    return (SIGN_IN_HTML % note).encode()


SIGN_IN_HTML = """<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1"><meta name="color-scheme" content="light"><title>Sessions: sign in</title>
<style>
:root{--bg:#eef0f4;--card:#fff;--text:#1a1d2d;--dim:#5d6275;--line:#d5d8e0;--field:#7b8194;--accent:#0a7388;--bad:#c2333a;color-scheme:light}
*{box-sizing:border-box}body{margin:0;min-height:100vh;display:grid;place-items:center;background:var(--bg);
color:var(--text);font:15px/1.5 system-ui,-apple-system,"Segoe UI",sans-serif;padding:16px}
form{width:100%%;max-width:360px;background:var(--card);border:1px solid var(--line);border-radius:14px;padding:28px;
box-shadow:0 12px 32px rgba(0,0,0,.12)}h1{margin:0 0 4px;font-size:22px}p{margin:0 0 18px;color:var(--dim)}
label{display:block;font-weight:600;margin-bottom:6px}input{width:100%%;font:inherit;padding:10px 12px;border-radius:9px;
border:1px solid var(--field);background:var(--bg);color:var(--text)}input:focus{outline:none;border-color:var(--accent);
box-shadow:0 0 0 3px color-mix(in srgb,var(--accent) 30%%,transparent)}button{margin-top:16px;width:100%%;font:inherit;
font-weight:650;padding:10px;border:0;border-radius:9px;background:var(--accent);color:#fff;cursor:pointer}
.bad{color:var(--bad);font-weight:600;margin:12px 0 0}
</style></head><body>
<form method="post" action="/login"><h1>Sessions</h1><p>Sign in once in this browser; it stays signed in for a year.</p>
<label for="pw">Password</label><input id="pw" name="password" type="password" autocomplete="current-password" autofocus required>
%s<button type="submit">Sign in</button></form></body></html>"""


def cookie_value(header, name=COOKIE):
    for part in (header or "").split(";"):
        k, _, v = part.strip().partition("=")
        if k == name:
            return v
    return ""


def request_token_ok(headers, token):
    """True when the request carries the page's token as a cookie or as `Authorization: Bearer`."""
    given = cookie_value(headers.get("Cookie"))
    auth = headers.get("Authorization") or ""
    if auth.lower().startswith("bearer "):
        given = auth[7:].strip()
    return bool(given) and hmac.compare_digest(given.encode(), token.encode())


def ui_url(port=None, host=None):
    """The link that opens the page signed in: /login?t=<token> sets the cookie and redirects to /. The https
    name is the first non-loopback entry of `hosts` in ui.json (a proxy's name); without one, the loopback
    address of the server."""
    tok = ui_token()
    conf = ui_conf()
    proxied = [h for h in (conf.get("hosts") or []) if isinstance(h, str) and h not in LOOPBACK]
    if proxied:
        return "https://%s/login?t=%s" % (proxied[0], tok)
    port, host = ui_settings(port, host)
    host = "127.0.0.1" if host in ("0.0.0.0", "") else host
    return "http://%s:%d/login?t=%s" % ("[%s]" % host if ":" in host else host, port, tok)


def ui_hosts():
    """Host names the page answers to: loopback names, plus any `hosts` in ui.json (a name a local reverse
    proxy forwards under)."""
    try:
        with open(os.path.join(sessions_home(), "ui.json")) as f:
            extra = json.load(f).get("hosts") or []
    except (OSError, ValueError, AttributeError):
        extra = []
    return set(LOOPBACK) | {h for h in extra if isinstance(h, str)}


def host_name(header):
    h = (header or "").strip().lower()
    if h.startswith("["):
        return h[1:h.find("]")] if "]" in h else ""
    return h.rsplit(":", 1)[0] if h.count(":") == 1 else h


def host_refusal(headers):
    """Why a request is refused for its Host (DNS rebinding makes a hostile page reach loopback under its own
    name), or None. Applies to every request, static files included."""
    host = headers.get("Host") or ""
    if host_name(host) not in ui_hosts():
        return "unknown Host %r; add it to \"hosts\" in ui.json if a proxy forwards under it" % host
    return None


def api_refusal(bound, headers, post):
    """Why the page API refuses this request, or None. The list shows what sessions are doing and the POSTs open
    tabs and stop sessions, so: the server must listen on loopback; the Host must be a name of this machine (DNS rebinding
    makes a hostile page reach loopback under its own name); a POST must come from this page (Origin equal to
    Host, Sec-Fetch-Site not cross-site) and be JSON, which a cross-origin form cannot send."""
    if bound not in ("127.0.0.1", "::1"):
        return "the page API is served only when sessions ui listens on loopback (it listens on %s)" % bound
    host = headers.get("Host") or ""
    why = host_refusal(headers)
    if why:
        return why
    if post:
        origin = headers.get("Origin") or ""
        if urlparse(origin).netloc != host or urlparse(origin).scheme not in ("http", "https"):
            return "a write must come from the sessions page itself (Origin %r)" % origin
        if headers.get("Sec-Fetch-Site") not in (None, "same-origin"):
            return "a write must come from the sessions page itself (Sec-Fetch-Site %s)" % headers.get("Sec-Fetch-Site")
        if not (headers.get("Content-Type") or "").lower().startswith("application/json"):
            return "a write must be application/json"
    return None



# ---------------------------------------------------------------- what the page reads and does

def _text(body, key, limit, required=True):
    v = body.get(key)
    if v is None and not required:
        return ""
    if not isinstance(v, str) or not v.strip() or len(v) > limit or "\x00" in v:
        raise SessionsError("sessions: %r must be text of at most %d characters." % (key, limit))
    return v


class Backend:
    """The page's data and writes, from core's modules (imported when first used). Each method returns JSON-able
    data or raises SessionsError, which the page shows."""

    def sessions(self):
        return {"rows": sessions.sessions_rows()}

    def open(self, target):
        import sessions_tab
        return sessions_tab.open(target)

    def stop(self, sid):
        return sessions.stop_target(sid)

    # Profiles and Skills: this computer's launch profiles and the skills each account can reach.

    def _profile_config(self):
        import sessions_profiles as prof
        return prof.Config(prof.settings(sessions_home()))

    def _profile_tools(self):
        import sessions_profiles as prof
        if not hasattr(Backend, "_tools"):
            Backend._tools = prof.ToolCache(sessions.claude_bin)
        return Backend._tools

    def _usage(self):
        """[(folder, sessions, last seen)]: the transcript folders of every account folder on this computer
        (~/.claude and each ~/.claude-<name>), plus the folders of the live sessions."""
        import sessions_profiles as prof
        home = prof.home()
        sources = []
        try:
            names = sorted(os.listdir(home))
        except OSError:
            names = []
        for n in names:
            if n == ".claude" or n.startswith(".claude-"):
                d = os.path.join(home, n, "projects")
                if os.path.isdir(d):
                    sources.append(prof.transcript_usage(d))
        try:
            live = [(r.get("cwd"), 1, time.time()) for r in sessions.sessions_rows() if r.get("cwd")]
        except Exception:  # no session list answered: the transcripts still say where sessions ran
            live = []
        return prof.merge_usage(live, *sources)

    def profiles(self, refresh=False):
        import sessions_profiles as prof
        cfg = self._profile_config()
        data = prof.read_config(cfg, self._profile_tools(), self._usage(), refresh)
        if not cfg.configured:
            data["notConfigured"] = not_configured()
        return data

    def profiles_write(self, path, body):
        import sessions_profiles as prof
        cfg = self._profile_config()
        try:
            if not cfg.configured:
                raise prof.ProfileError(409, not_configured())
            if path == "/api/profiles/folder":
                profile = body.get("profile")
                if profile is not None and not isinstance(profile, str):
                    raise prof.ProfileError(400, "profile must be a name or null")
                return 200, prof.set_folder_profile(cfg, self._usage(), body.get("folder"), profile)
            return 200, prof.save_profile(cfg, self._profile_tools(), body)
        except prof.ProfileError as e:
            return e.status, {"error": str(e)}

    def _skills_ctx(self):
        import socket
        import sessions_skills as sk
        return sk.Ctx(sessions_home=sessions_home(), claude_bin=sessions.claude_bin(),
                      machine=socket.gethostname().split(".")[0] or "this computer")

    def skills(self):
        import sessions_skills as sk
        import sessions_skills_ctl as ctl
        ctx = self._skills_ctx()
        env = sk.scan(ctx)
        env["last"] = ctl.last_change(ctx)
        return sk.merge({ctx.machine: env})

    def accounts(self):
        """Reads every login (seconds: `claude mcp list` checks each server) and keeps the answer as the last
        reading, which /api/accounts/last shows at once the next time the tab opens."""
        import sessions_accounts as acc
        data = acc.compare(self._skills_ctx())
        data["readAt"] = time.time()
        self._keep_accounts(data)
        return self._accounts_decorated(data)

    def accounts_last(self):
        """The last reading of the logins, from disk in milliseconds, or {"none": true} before the first."""
        try:
            with open(os.path.join(sessions_home(), ACCOUNTS_LAST)) as f:
                data = json.load(f)
        except (OSError, ValueError):
            return {"none": True}
        if not isinstance(data, dict) or not isinstance(data.get("accounts"), list):
            return {"none": True}
        return self._accounts_decorated(data)

    def _keep_accounts(self, data):
        path = os.path.join(sessions_home(), ACCOUNTS_LAST)
        tmp = "%s.%d.tmp" % (path, os.getpid())
        try:
            os.makedirs(sessions_home(), exist_ok=True)
            with open(tmp, "w") as f:
                json.dump(data, f)
            os.replace(tmp, path)
        except OSError as e:
            log_line("page: could not keep the last reading of the logins: %s" % e)

    def _accounts_decorated(self, data):
        """What is read from local files each time (profiles, hidden servers, clean-up hints), never kept."""
        import sessions_cleanup as cu
        import sessions_profiles as prof
        ctx = self._skills_ctx()
        cfg = self._profile_config()
        profiles = prof.read_profiles(cfg) if cfg.configured else []
        data.update(cu.extras(prof.settings(sessions_home()), profiles, ctx.home))
        data["removed"] = cu.removed(sessions_home())
        data["suggestions"] = cu.suggest(data)
        return data

    def accounts_save(self, body):
        import sessions_cleanup as cu
        cfg = self._profile_config()
        try:
            res = cu.save(self._skills_ctx(), cfg, sessions_home(), body)
        except cu.CleanupError as e:
            return e.status, {"error": str(e)}
        Backend._start = None  # what the logins give changed; /api/start reads them again
        return 200, res

    def start(self, refresh=False):
        """The joined answer of sessions_start.py. Reading every login takes seconds, so that part is kept for
        START_TTL seconds; ?refresh=1 reads it again. The folders and profiles are read every time."""
        import sessions_accounts as acc
        import sessions_profiles as prof
        import sessions_skills as sk
        import sessions_start
        with START_LOCK:
            kept = getattr(Backend, "_start", None)
            if refresh or kept is None or time.time() - kept[0] > START_TTL:
                env = sk.scan(self._skills_ctx())
                kept = Backend._start = (time.time(), acc.compare(self._skills_ctx(), env), env.get("sources") or [])
        data = sessions_start.build(prof.settings(sessions_home()), self.profiles(refresh), kept[1], kept[2])
        if not data["configured"]:
            data["notConfigured"] = not_configured()
        return data

    def skills_op(self, op):
        """One control op for this computer. The page names the computer node it shows; any other is refused."""
        import sessions_skills_ctl as ctl
        ctx = self._skills_ctx()
        machine = op.pop("machine", ctx.machine)
        if machine != ctx.machine:
            return 400, {"error": "no such machine on this page: %r (sessions shows only this computer)" % machine}
        res = ctl.run(ctx, op)
        return (400 if "error" in res else 200), res


class FixtureBackend(Backend):
    """Reads sessions.json and the other fixture files from a folder and records every write in writes.json."""

    def __init__(self, folder):
        self.folder = folder

    def _read(self, name):
        try:
            with open(os.path.join(self.folder, name), encoding="utf-8") as f:
                return json.load(f)
        except (OSError, ValueError):
            raise SessionsError("sessions: no %s in the fixtures folder." % name)

    def _wrote(self, entry):
        path = os.path.join(self.folder, "writes.json")
        try:
            with open(path, encoding="utf-8") as f:
                items = json.load(f)
        except (OSError, ValueError):
            items = []
        items.append(entry)
        with open(path, "w", encoding="utf-8") as f:
            json.dump(items, f)

    def sessions(self):
        rows = self._read("sessions.json")
        return {"rows": rows["rows"] if isinstance(rows, dict) else rows}

    def _label(self, sid):
        return next((r.get("name") or sid for r in self.sessions()["rows"] if r.get("id") == sid), sid)

    def open(self, target):
        """The shape sessions_tab.open gives: what it did and the session's label."""
        self._wrote({"open": target})
        return {"action": "opened", "id": target, "label": self._label(target), "command": ""}

    def stop(self, sid):
        """The shape sessions.stop_target gives."""
        self._wrote({"stop": sid})
        return {"stopped": True, "id": sid, "label": self._label(sid)}

    def profiles(self, refresh=False):
        return self._read("profiles.json")

    def profiles_write(self, path, body):
        self._wrote({path: body})
        if path == "/api/profiles/folder":
            name = body.get("profile")
            return 200, {"source": {"kind": "here" if name else "none", "profile": name, "from": None,
                                    "content": "profile %s\n" % name if name else None}}
        return 200, {"committed": True, "pushed": True, "hasRemote": True, "commit": "0000000", "pushError": None,
                     "message": "profiles: %s" % body.get("name")}

    def skills(self):
        data = self._read("skills.json")
        last = self._skills_state().get("last")
        for m in data.get("machines") or []:
            m["last"] = last if last and not last.get("undone") else m.get("last")
        return data

    # The Skills ops answer in the shapes sessions_skills_ctl gives (preview, apply, undo, commit, file), so the page
    # walks its whole save on the fixtures. Nothing is written but writes.json and skills_state.json (the last change).

    def _skills_state(self):
        try:
            return self._read("skills_state.json")
        except SessionsError:
            return {}

    def _skill_files(self):
        """{file path: (source, skill, file node)} of the fixture tree."""
        out = {}
        for m in self._read("skills.json").get("machines") or []:
            for src in m.get("c") or []:
                for sk in src.get("c") or []:
                    for f in sk.get("c") or []:
                        if f.get("k") == "file":
                            out[f["path"]] = (src, sk, f)
        return out

    @staticmethod
    def _file_text(sk, f):
        """A fixture file's text: a SKILL.md gets its front matter from the skill, then each section and its rules."""
        lines = ["---", "name: %s" % sk["t"], "description: %s" % sk.get("x", ""), "---"] if f["t"] == "SKILL.md" else []
        for sec in f.get("c") or []:
            lines += ["", "## %s" % sec["t"], ""] + [r.get("x") or r["t"] for r in sec.get("c") or []]
        return "\n".join(lines) + "\n"

    def _skills_plan(self, changes):
        if not isinstance(changes, list) or not changes:
            raise SessionsError("nothing would change")
        files, items, settings, done = self._skill_files(), [], [], []
        cfgs = {c["name"]: c for m in self._read("skills.json").get("machines") or [] for c in m.get("configs") or []}
        for ch in changes:
            kind = ch.get("kind") if isinstance(ch, dict) else None
            if kind in ("file", "description"):
                path = ch.get("path") if kind == "file" else next((p for p, (_, sk, f) in files.items()
                                                                   if sk["path"] == ch.get("skill") and f["t"] == "SKILL.md"), None)
                if path not in files:
                    raise SessionsError("no file at %s in any skill" % (path or ch.get("skill")))
                if not isinstance(ch.get("text"), str):
                    raise SessionsError("a %s change needs its text" % kind)
                src, sk, f = files[path]
                before = self._file_text(sk, f)
                after = ch.get("text") if kind == "file" else before.replace("description: %s" % sk.get("x", ""),
                                                                              "description: %s" % ch.get("text"), 1)
                diff = "".join(difflib.unified_diff(before.splitlines(True), after.splitlines(True), path, path))
                done.append({"path": path, "diff": diff, "repo": src.get("repo") or "", "branch": "main" if src.get("repo") else "",
                             "dirty": "", "others": 0})
                items.append({"label": "%s of %s" % ("the file" if kind == "file" else "the description", sk["t"])})
            elif kind in ("plugin", "mode", "setting"):
                cfg = cfgs.get(ch.get("cfg"))
                if not cfg:
                    raise SessionsError("no account %s" % ch.get("cfg"))
                what = {"plugin": lambda: "%s %s" % (ch.get("id"), "on" if ch.get("on") else "off"),
                        "mode": lambda: "%s: %s" % (ch.get("skill"), ch.get("mode")),
                        "setting": lambda: "%s.%s = %s" % (ch.get("id"), ch.get("key"), json.dumps(ch.get("value")))}[kind]()
                settings.append({"path": cfg["settings"], "diff": "+ %s\n" % what})
                items.append({"label": "%s in %s" % (what, cfg["name"])})
            else:
                raise SessionsError("unknown change %r" % kind)
        token = hashlib.sha256(json.dumps(changes, sort_keys=True).encode()).hexdigest()[:16]
        return {"token": token, "items": items, "files": done, "settings": settings, "cost": {}, "warnings": []}

    def skills_op(self, op):
        self._wrote({"skills_op": op})
        name = op.get("op")
        try:
            if name == "preview":
                return 200, dict(self._skills_plan(op.get("changes")), machine=op.get("machine"))
            if name == "apply":
                plan = self._skills_plan(op.get("changes"))
                if plan["token"] != str(op.get("token")):
                    raise SessionsError("something changed on disk since the preview: preview again")
                now = time.time()
                label = "; ".join(i["label"] for i in plan["items"])[:300]
                last = {"id": "c%d" % int(now * 1000), "at": now, "label": label, "sets": len(plan["settings"]),
                        "files": [{"shown": f["path"], "repo": f["repo"], "clean_before": bool(f["repo"]), "committed": ""}
                                  for f in plan["files"]]}
                self._save_state({"last": last})
                confirmed = [{"what": f["path"], "ok": True} for f in plan["files"]] + \
                            [{"what": s["path"], "ok": True} for s in plan["settings"]]
                return 200, {"id": last["id"], "confirmed": confirmed, "all_ok": True, "read_at": now, "label": label}
            last = self._skills_state().get("last")
            live = last if last and not last.get("undone") else None
            if name == "undo":
                if not live or live["id"] != str(op.get("id")):
                    raise SessionsError("only the newest change can be undone")
                live["undone"] = time.time()
                self._save_state({"last": live})
                return 200, {"id": live["id"], "label": live["label"], "read_at": time.time(),
                             "confirmed": [{"what": f["shown"], "ok": True} for f in live["files"]]}
            if name == "commit":
                if not live or live["id"] != str(op.get("id")):
                    raise SessionsError("no such change to commit")
                msg = op.get("message")
                if not isinstance(msg, str) or not msg.strip() or "\n" in msg or "\r" in msg:
                    raise SessionsError("the commit message is one line")
                if len(msg.strip()) > 200:
                    raise SessionsError("the commit message is longer than 200 characters")
                todo = [f for f in live["files"] if f["repo"] and f["clean_before"] and not f["committed"]]
                if not todo:
                    raise SessionsError("nothing of this change can be committed by the page")
                for f in todo:
                    f["committed"] = "0000000"
                self._save_state({"last": live})
                return 200, {"commits": [{"repo": r, "commit": "0000000", "pushed": bool(op.get("push")), "push_error": ""}
                                         for r in dict.fromkeys(f["repo"] for f in todo)]}
            if name == "file":
                path = str(op.get("path"))
                files = self._skill_files()
                if path not in files:
                    raise SessionsError("no file at %s in any skill" % path)
                src, sk, f = files[path]
                text = self._file_text(sk, f)
                return 200, {"path": path, "text": text, "base": hashlib.sha256(text.encode()).hexdigest(), "ro": src.get("ro") or "",
                             "repo": src.get("repo") or "", "branch": "main" if src.get("repo") else "", "dirty": "", "others": 0}
            raise SessionsError("unknown op")
        except SessionsError as e:
            return 400, {"error": str(e)}

    def _save_state(self, data):
        with open(os.path.join(self.folder, "skills_state.json"), "w", encoding="utf-8") as f:
            json.dump(data, f)

    def accounts_last(self):
        """accounts_last.json of the folder when it is there (the e2e check writes one), else no last reading."""
        try:
            return self._read("accounts_last.json")
        except SessionsError:
            return {"none": True}

    def accounts(self):
        import sessions_cleanup as cu
        try:  # accounts_delay holds seconds a live read takes, so a check can see the last reading shown meanwhile
            time.sleep(min(float(open(os.path.join(self.folder, "accounts_delay")).read()), 10))
        except (OSError, ValueError):
            pass
        data = self._read("accounts.json")
        if "suggestions" not in data:
            data["suggestions"] = cu.suggest(data)
        return data

    def accounts_save(self, body):
        self._wrote({"/api/accounts/save": body})
        return 200, {"done": [{"kind": c.get("kind")} for c in body.get("changes") or []], "errors": []}

    def start(self, refresh=False):
        import sessions_start
        machines = self._read("skills.json").get("machines") or [{}]
        return sessions_start.build(self._read("start.json"), self._read("profiles.json"), self._read("accounts.json"),
                                 machines[0].get("c") or [])


NOT_CONFIGURED = ("Profiles are not set up on this computer: write %s with at least \"roots\" "
                  "(the folders that hold claude/profiles/<name>.args; see sessions_profiles.py).")


def not_configured():
    """Why Profiles cannot run: profiles.json is missing, or is there and cannot be read."""
    import sessions_profiles as prof
    why = prof.read_settings(sessions_home())[1]
    return why + "; fix it and read again" if why else NOT_CONFIGURED % os.path.join(sessions_home(), "profiles.json")


def profile_cmd(cmd, folder=None, name=None, as_json=False):
    """`sessions profile ls|show|set`: the Profiles view in the terminal."""
    import sessions_profiles as prof
    b = Backend()
    cfg = b._profile_config()
    if not cfg.configured:
        raise SessionsError(not_configured())
    label = lambda s: (s["profile"] or "custom file") if s["kind"] in ("here", "inherited") else (  # noqa: E731
        "custom file" if s["kind"] == "custom" else "none (the launcher's defaults)")
    where = lambda s: {"here": "set here", "inherited": "from %s" % s["from"], "none": "",  # noqa: E731
                       "custom": "hand-written"}[s["kind"]]
    if cmd == "ls":
        folders = prof.scan_folders(b._usage(), cfg)
        if as_json:
            print(json.dumps({"folders": folders, "profiles": prof.read_profiles(cfg)}, indent=2))
            return
        for f in folders:
            print("%-50s %-14s %s" % (f["display"], label(f["source"]), where(f["source"])))
        return
    path = os.path.abspath(os.path.expanduser(folder or "."))
    if cmd == "show":
        src = prof.resolve_source(path)
        p = next((x for x in prof.read_profiles(cfg) if x["name"] == src["profile"]), None)
        if as_json:
            print(json.dumps({"folder": path, "source": src, "profile": p}, indent=2))
            return
        print("%s runs %s%s" % (prof.tilde(path), label(src), (", " + where(src)) if where(src) else ""))
        if src["content"]:
            print(src["content"].rstrip())
        if p:
            print("kept in %s" % p["repo"])
            for d in p["pluginDirs"]:
                print("  plugin dir  %s" % d)
            for d in p["denied"]:
                print("  denied      %s" % d)
            for d in p["disabledPlugins"]:
                print("  plugin off  %s" % d)
        return
    try:
        res = prof.set_folder_profile(cfg, None, path, None if name == "inherit" else name, any_folder=True)
    except prof.ProfileError as e:
        raise SessionsError("sessions: %s" % e)
    src = res["source"]
    print("%s now runs %s%s" % (prof.tilde(path), label(src), (", " + where(src)) if where(src) else ""))


def default_backend():
    folder = os.environ.get(FIXTURES_ENV)
    return FixtureBackend(folder) if folder else Backend()


def page_post(path, body, backend):
    """The page's writes -> (status, json). A request names a session by id. It never carries a command."""
    try:
        if path == "/api/open":
            return 200, backend.open(_text(body, "id", 16))
        if path == "/api/stop":
            return 200, backend.stop(_text(body, "id", 16))
        if path in ("/api/profiles/folder", "/api/profiles/save"):
            return backend.profiles_write(path, body)
        if path == "/api/skills/op":
            return backend.skills_op(body)
        if path == "/api/accounts/save":
            return backend.accounts_save(body)
        return 404, {"error": "not found"}
    except SessionsError as e:
        return 400, {"error": str(e).splitlines()[0] if str(e) else "failed"}


def make_handler(backend, token):
    writes = PAGE_POSTS
    api = {"/api/sessions": backend.sessions,  # loopback only, like the writes
           "/api/profiles": backend.profiles, "/api/skills": backend.skills,
           "/api/accounts": backend.accounts, "/api/accounts/last": backend.accounts_last,
           "/api/start": backend.start}

    class Handler(BaseHTTPRequestHandler):
        server_version = "sessions-page"
        timeout = 30  # a client that connects and says nothing must not hold a thread and a socket forever

        def log_message(self, *a):
            pass

        def send_body(self, code, ctype, data, extra=()):
            self.send_response(code)
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Referrer-Policy", "no-referrer")
            for k, v in extra:
                self.send_header(k, v)
            self.end_headers()
            self.wfile.write(data)

        def send_json(self, code, data):
            self.send_body(code, "application/json", json.dumps(data).encode())

        def refuse(self, post, strict=True):
            """403 for a request the page must not answer (Host, and for the API and writes the loopback and
            Origin rules); 401 without the token. True when it answered."""
            why = api_refusal(self.server.server_address[0], self.headers, post) if strict \
                else host_refusal(self.headers)
            if why:
                self.send_json(403, {"error": why})
                return True
            if not request_token_ok(self.headers, token) and not sessions_gate.admits(self.headers):
                if urlparse(self.path).path == "/":
                    self.send_body(401, "text/html; charset=utf-8", sign_in_page(False))
                    return True
                self.send_json(401, {"error": "not signed in: run `sessions ui url` on the machine that serves "
                                              "this page and open the link it prints"})
                return True
            return False

        def login(self, given=None):
            why = host_refusal(self.headers)
            if why:
                return self.send_json(403, {"error": why})
            form = given is not None
            if not form:
                given = (parse_qs(urlparse(self.path).query).get("t") or [""])[0]
            if not given or not hmac.compare_digest(given.encode(), token.encode()):
                if form:
                    time.sleep(1)  # a password typed from memory is short: make guessing slow
                    return self.send_body(401, "text/html; charset=utf-8", sign_in_page(True))
                return self.send_body(401, "text/html; charset=utf-8", sign_in_page("link"))
            cookie = "%s=%s; Path=/; HttpOnly; SameSite=Strict; Max-Age=31536000" % (COOKIE, token)
            if (self.headers.get("X-Forwarded-Proto") or "").split(",")[0].strip().lower() == "https":
                cookie += "; Secure"  # only ever added, never trusted to loosen anything
            self.send_body(303, "text/plain", b"signed in", [("Location", "/"), ("Set-Cookie", cookie)])

        def do_POST(self):
            self.handle_post()

        def handle_post(self):
            path = urlparse(self.path).path
            if path == "/login":
                n = int(self.headers.get("Content-Length") or 0)
                fields = parse_qs(self.rfile.read(min(n, 4096)).decode("utf-8", "replace"))
                return self.login((fields.get("password") or [""])[0])
            if path not in writes:
                return self.send_json(404, {"error": "not found"})
            if self.refuse(True):
                return
            try:
                n = int(self.headers.get("Content-Length") or 0)
                if n > (SKILLS_POST_MAX if path == "/api/skills/op" else POST_MAX):
                    raise ValueError("too large")
                body = json.loads(self.rfile.read(n) or b"{}")
                if not isinstance(body, dict):
                    raise ValueError("not an object")
            except ValueError as e:
                return self.send_json(400, {"error": "bad request: %s" % e})
            try:
                code, data = page_post(path, body, backend)
            except Exception as e:
                code, data = 500, {"error": str(e)}
            self.send_json(code, data)

        def do_GET(self):
            self.handle_get()

        def handle_get(self):
            path = urlparse(self.path).path
            if path == "/login":
                return self.login()
            if self.refuse(False, strict=path.startswith("/api/")):
                return
            if path in api:
                try:
                    refresh = "refresh" in parse_qs(urlparse(self.path).query)
                    data = api[path](refresh) if path in ("/api/profiles", "/api/start") else api[path]()
                except SessionsError as e:
                    return self.send_json(502, {"error": str(e).splitlines()[0] if str(e) else "failed"})
                except Exception as e:  # a broken read is shown, never fatal
                    log_line("page: %s failed: %s" % (path, e))
                    return self.send_json(500, {"error": str(e)})
                return self.send_json(200, data)
            if path.startswith("/api/"):
                return self.send_json(404, {"error": "not found"})
            name = "index.html" if path == "/" else path.lstrip("/")
            full = os.path.realpath(os.path.join(UI_DIR, name))
            ext = os.path.splitext(full)[1]
            if os.path.dirname(full) != os.path.realpath(UI_DIR) or ext not in TYPES or not os.path.isfile(full):
                return self.send_body(404, "text/plain", b"not found")
            with open(full, "rb") as f:
                self.send_body(200, TYPES[ext], f.read())

        do_HEAD = do_GET

    return Handler


def make_server(port=None, host=None, backend=None):
    port, host = ui_settings(port, host)
    token = ui_token()
    srv = ThreadingHTTPServer((host, port), make_handler(backend or default_backend(), token))
    srv.daemon_threads = True
    srv.sessions_token = token
    return srv


def serve(port=None, host=None):
    try:
        srv = make_server(port, host)
    except OSError as e:
        raise SessionsError("sessions: cannot listen on %s:%s (%s)." % (host or ui_settings()[1], port or ui_settings()[0], e))
    print("sessions page on http://%s:%d/ (sign in with the link `sessions ui url` prints)" % srv.server_address[:2], flush=True)
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass


def verb(what, port=None, host=None):
    """`sessions ui`: serve, or print the sign-in link (`url`)."""
    if what == "url":
        print(ui_url(port, host))
    else:
        serve(port, host)
