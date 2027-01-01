"""The page (sessions_page.py, ui/): its guards, its routes and what the front end may not contain. Self-contained:
a temp SESSIONS_HOME, the fixture JSON of ui/fixtures and no other part of the sessions."""
import http.client
import json
import os
import shutil
import stat
import sys
import threading
import types
import urllib.error
import urllib.parse
import urllib.request

import pytest

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)
import sessions  # noqa: E402
import sessions_page  # noqa: E402

UI = os.path.join(ROOT, "ui")


@pytest.fixture
def home(tmp_path, monkeypatch):
    h = tmp_path / "home"
    h.mkdir(mode=0o700)
    fix = tmp_path / "fixtures"
    shutil.copytree(os.path.join(UI, "fixtures"), fix)
    monkeypatch.setenv("SESSIONS_HOME", str(h))
    monkeypatch.setenv("SESSIONS_SHARED_TOKEN_FILE", str(tmp_path / "no-shared-token"))
    monkeypatch.setenv("SESSIONS_PAGE_FIXTURES", str(fix))
    return types.SimpleNamespace(path=h, fix=fix)


@pytest.fixture
def server(home):
    srv = sessions_page.make_server(port=0)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    base = "http://127.0.0.1:%d" % srv.server_address[1]

    def get(path, raw=False, headers=None):
        h = {"Authorization": "Bearer " + srv.sessions_token}
        h.update(headers or {})
        h = {k: v for k, v in h.items() if v is not None}
        try:
            r = urllib.request.urlopen(urllib.request.Request(base + path, headers=h), timeout=20)
        except urllib.error.HTTPError as e:
            return e.code, e.read()
        body = r.read()
        return r.status, body if raw else json.loads(body)

    def post(path, body, headers=None, raw_body=None):
        host = "127.0.0.1:%d" % srv.server_address[1]
        h = {"Host": host, "Origin": "http://" + host, "Content-Type": "application/json",
             "Authorization": "Bearer " + srv.sessions_token}
        h.update(headers or {})
        h = {k: v for k, v in h.items() if v is not None}
        data = raw_body if raw_body is not None else json.dumps(body).encode()
        try:
            r = urllib.request.urlopen(urllib.request.Request(base + path, data=data, method="POST", headers=h), timeout=20)
        except urllib.error.HTTPError as e:
            return e.code, json.loads(e.read() or b"{}")
        return r.status, json.loads(r.read())
    get.srv, get.base, get.post = srv, base, post
    yield get
    srv.shutdown()
    srv.server_close()


def raw(srv, method, path, headers=None, body=None):
    c = http.client.HTTPConnection("127.0.0.1", srv.server_address[1], timeout=10)
    c.request(method, path, body=body, headers=headers or {})
    r = c.getresponse()
    out = (r.status, dict(r.getheaders()), r.read())
    c.close()
    return out


def written(home):
    try:
        return json.load(open(home.fix / "writes.json"))
    except OSError:
        return []


# ---------------------------------------------------------------- files and routes

def test_the_page_and_its_files_are_served_and_nothing_else(server):
    code, body = server("/", raw=True)
    assert code == 200 and b"<title>Sessions</title>" in body and b'id="view-sessions"' in body and b"cluster" not in body.lower()
    for name in ("/app.js", "/app.css", "/backdrop.css", "/code-theme.css"):
        assert server(name, raw=True)[0] == 200, name
    for gone in ("/../sessions.py", "/%2e%2e/sessions.py", "/nope.html", "/machine-main.webp", "/sessions-find.js",
                 "/fixtures/sessions.json"):
        assert server(gone, raw=True)[0] == 404, gone


def test_the_sessions_read_answers_the_fixture_shape_and_the_cluster_routes_are_gone(server):
    code, data = server("/api/sessions")
    assert code == 200 and {"id", "sessionId", "name", "kind", "state", "where", "cwd"} <= set(data["rows"][0])
    assert server("/api/clusters", raw=True)[0] == 404
    assert server.post("/api/clusters/brief", {})[0] == 404


def test_the_joined_answer_is_served_and_its_page_files_too(server):
    code, data = server("/api/start")
    assert code == 200 and data["configured"] and data["hasCommands"] and data["jobProfile"] == "job"
    assert [c["name"] for c in data["commands"]] == ["@main", "@second", "@work"]
    assert set(data["results"]["@main"]) == {"", "job", "personal"} and "job" not in data["results"]["@work"]
    mail = next(t for t in data["tools"] if t["label"] == "Mail")
    assert data["results"]["@main"]["personal"][mail["id"]] == {"on": False, "forms": {"mcp:claude_ai_Mail": "off-profile"}}
    assert data["results"]["@second"][""][mail["id"]]["forms"] == {"mcp:claude_ai_Mail": "sign-in"}
    assert server("/api/start?refresh=1")[0] == 200
    for name in ("/grid.js", "/grid.css", "/kit.css"):
        assert server(name, raw=True)[0] == 200, name


def test_no_route_names_another_computer_or_a_service_and_the_old_ones_answer_404(server):
    for path in ("/api/machines", "/api/sessions/open", "/api/members", "/api/session/owner", "/api/nope"):
        assert server(path, raw=True)[0] == 404, path
    for path in ("/api/session/take", "/api/session/journal", "/api/sessions/open", "/api/ask", "/api/sessions/rename"):
        assert server.post(path, {})[0] == 404, path
    assert sessions_page.PAGE_POSTS == ("/api/open", "/api/stop", "/api/profiles/folder",
                                     "/api/profiles/save", "/api/skills/op",  # Profiles and Skills, restored 12 Dec 2026
                                     "/api/accounts/save")  # login clean-ups, 12 Dec 2026


def test_the_server_takes_its_port_from_ui_json_and_binds_loopback(home):
    assert sessions_page.ui_settings() == (8797, "127.0.0.1")
    json.dump({"port": 8123}, open(home.path / "ui.json", "w"))
    assert sessions_page.ui_settings() == (8123, "127.0.0.1")
    assert sessions_page.ui_settings(9000, "0.0.0.0") == (9000, "0.0.0.0")


# ---------------------------------------------------------------- what the front end may not hold

def ui_texts():
    for name in sorted(os.listdir(UI)):
        path = os.path.join(UI, name)
        if os.path.isfile(path) and name not in ("backdrop.css", "code-theme.css"):
            yield name, open(path).read()


def test_the_page_never_uses_innerhtml_or_an_external_script():
    for name, text in ui_texts():
        assert "innerHTML" not in text and "http://" not in text.replace("http://www.w3.org/", "") \
            and "https://" not in text, name


def test_the_page_knows_no_other_computer_and_runs_no_timer():
    js = open(os.path.join(UI, "app.js")).read()
    assert js.lower().count("machine") == 0
    for name, text in ui_texts():
        assert "setInterval" not in text, name
    import re
    for gone in (r"\bowner\b", r"\bfold\b", r"\bHidden\b", "/api/machines", "/api/sessions/open", "find="):
        assert not re.search(gone, js), gone


def test_the_page_has_no_native_select_and_four_cut_buttons_are_gone():
    html = open(os.path.join(UI, "index.html")).read()
    for name, text in ui_texts():
        assert "<select" not in text, name
    for gone in ("Message all", "Collect reports", "Add member"):
        assert gone not in html and gone not in open(os.path.join(UI, "app.js")).read()
    assert html.index('id="view-sessions"') < html.index('id="view-profiles"')


def test_the_page_sits_on_the_backdrop_and_stays_light():
    html = open(os.path.join(UI, "index.html")).read()
    assert '<body class="bd bd-mist bd-soft">' in html
    assert "bd-themed" not in html and 'content="light"' in html
    assert "prefers-color-scheme: dark" not in open(os.path.join(UI, "app.css")).read()


def test_the_page_has_an_inline_svg_favicon_and_the_title_sessions():
    import xml.dom.minidom
    html = open(os.path.join(UI, "index.html")).read()
    assert "<title>Sessions</title>" in html
    href = html.split('rel="icon" type="image/svg+xml" href="')[1].split('"')[0]
    svg = urllib.parse.unquote(href.split(",", 1)[1])
    assert xml.dom.minidom.parseString(svg).documentElement.tagName == "svg" and "#00d7d7" in svg and "circle" in svg


# ---------------------------------------------------------------- writes never carry a command

def test_open_names_a_session_and_nothing_else(server, home):
    assert server.post("/api/open", {"id": "1f3a9c02"})[0] == 200
    assert written(home) == [{"open": "1f3a9c02"}]
    for bad in ({}, {"id": ""}, {"id": 5}, {"id": "x" * 17}, {"cluster": "c"}, {"member": "m"}, {"id": None}):
        code, data = server.post("/api/open", bad)
        assert code == 400 and "error" in data, bad
    assert len(written(home)) == 1


def test_a_command_in_a_body_is_ignored_and_never_run(server, home):
    code, _ = server.post("/api/open", {"id": "1f3a9c02", "command": "touch /tmp/pwned", "argv": ["sh"]})
    assert code == 200 and written(home) == [{"open": "1f3a9c02"}]
    assert not os.path.exists("/tmp/pwned")
    src = open(os.path.join(ROOT, "sessions_page.py")).read()
    assert "shell=True" not in src and "os.system" not in src and "subprocess" not in src


def test_stop_takes_only_its_own_field(server, home):
    assert server.post("/api/stop", {"id": "1f3a9c02"})[0] == 200
    assert server.post("/api/stop", {})[0] == 400
    assert written(home) == [{"stop": "1f3a9c02"}]


def test_a_write_must_come_from_the_page_itself(server, home):
    host = "127.0.0.1:%d" % server.srv.server_address[1]
    for headers in ({"Origin": "http://evil.example"}, {"Origin": None}, {"Sec-Fetch-Site": "cross-site"},
                    {"Content-Type": "text/plain"}, {"Host": "evil.example"}):
        code, data = server.post("/api/stop", {"id": "1f3a9c02"}, headers)
        assert code == 403, (headers, code)
    code, data = server.post("/api/stop", None, raw_body=b"[1]")
    assert code == 400
    code, data = server.post("/api/stop", None, raw_body=b"{not json")
    assert code == 400
    assert written(home) == [] and host


def test_a_read_that_fails_is_a_json_error_not_a_crash(server, home):
    os.remove(home.fix / "sessions.json")
    code, data = server("/api/sessions")
    assert code == 502 and b"sessions.json" in data
    assert server("/api/profiles")[0] == 200


# ---------------------------------------------------------------- the page's token

def test_nothing_is_served_without_the_token_and_the_401_says_what_to_run(server):
    for path in ("/app.js", "/app.css", "/api/sessions", "/api/profiles", "/api/nope"):
        code, body = server(path, raw=True, headers={"Authorization": None})
        assert code == 401 and b"sessions ui url" in body, path
        assert len(body.decode().strip().splitlines()) == 1


def test_a_wrong_token_or_a_wrong_scheme_is_refused(server):
    for h in ({"Authorization": "Bearer nope"}, {"Authorization": "Basic " + server.srv.sessions_token},
              {"Authorization": None, "Cookie": "sessions_ui=nope"}, {"Authorization": None, "Cookie": "other=" + server.srv.sessions_token}):
        assert server("/api/sessions", raw=True, headers=h)[0] == 401


def test_the_bearer_header_and_the_cookie_each_open_the_api(server):
    tok = server.srv.sessions_token
    assert server("/api/sessions", headers={"Authorization": None, "Cookie": "a=b; sessions_ui=%s; c=d" % tok})[0] == 200
    assert server("/api/sessions", headers={"Authorization": "bearer " + tok})[0] == 200


def test_a_write_without_the_token_is_refused_before_anything_happens(server, home):
    code, _ = server.post("/api/stop", {"id": "1f3a9c02"}, {"Authorization": None})
    assert code == 401 and written(home) == []


def test_login_sets_a_strict_http_only_cookie_and_redirects_without_the_token(server):
    srv, tok = server.srv, server.srv.sessions_token
    code, h, _ = raw(srv, "GET", "/login?t=" + tok)
    cookie = h["Set-Cookie"]
    assert code == 303 and h["Location"] == "/" and "t=" not in h["Location"]
    assert cookie.startswith("sessions_ui=" + tok) and "HttpOnly" in cookie and "SameSite=Strict" in cookie
    assert "Secure" not in cookie and h["Referrer-Policy"] == "no-referrer"
    assert raw(srv, "GET", "/api/sessions", {"Cookie": cookie.split(";")[0]})[0] == 200


def test_login_through_an_https_proxy_marks_the_cookie_secure(server):
    code, h, _ = raw(server.srv, "GET", "/login?t=" + server.srv.sessions_token, {"X-Forwarded-Proto": "https"})
    assert code == 303 and "; Secure" in h["Set-Cookie"]
    code, h, _ = raw(server.srv, "GET", "/login?t=" + server.srv.sessions_token, {"X-Forwarded-Proto": "http"})
    assert "Secure" not in h["Set-Cookie"]


def test_login_with_a_wrong_or_missing_token_sets_nothing(server):
    for path in ("/login", "/login?t=", "/login?t=wrong"):
        code, h, _ = raw(server.srv, "GET", path)
        assert code == 401 and "Set-Cookie" not in h


def test_every_get_and_the_static_files_check_the_host_even_with_the_token(server):
    for path in ("/", "/app.js", "/app.css", "/api/sessions", "/api/profiles", "/login?t=" + server.srv.sessions_token):
        code, body = server(path, raw=True, headers={"Host": "evil.example"})
        assert code == 403 and b"unknown Host" in body, path


def test_the_api_is_served_only_on_a_loopback_bind():
    assert sessions_page.api_refusal("0.0.0.0", {"Host": "127.0.0.1:8797"}, False)
    assert sessions_page.api_refusal("127.0.0.1", {"Host": "127.0.0.1:8797"}, False) is None
    assert sessions_page.api_refusal("::1", {"Host": "[::1]:8797"}, False) is None


def test_the_token_is_made_once_kept_private_and_leaves_the_other_keys(home):
    path = home.path / "ui.json"
    json.dump({"port": 8123, "hosts": ["sessions.proxy.example"]}, open(path, "w"))
    os.chmod(path, 0o644)
    tok = sessions_page.ui_token()
    assert len(tok) >= 40 and sessions_page.ui_token() == tok
    assert stat.S_IMODE(os.stat(path).st_mode) == 0o600
    assert json.load(open(path)) == {"port": 8123, "hosts": ["sessions.proxy.example"], "token": tok}


def test_ui_url_prints_a_login_link_with_the_token(home):
    tok = sessions_page.ui_token()
    assert sessions_page.ui_url() == "http://127.0.0.1:8797/login?t=%s" % tok
    json.dump({"hosts": ["sessions.proxy.example"], "token": tok}, open(home.path / "ui.json", "w"))
    assert sessions_page.ui_url() == "https://sessions.proxy.example/login?t=%s" % tok


def test_the_page_without_the_cookie_is_a_sign_in_form(server):
    code, h, body = raw(server.srv, "GET", "/")
    assert code == 401 and h["Content-Type"].startswith("text/html")
    assert b'<form method="post" action="/login">' in body and b'name="password"' in body and b"not right" not in body


def test_the_sign_in_form_stays_light_and_its_button_text_is_readable(server):
    import re
    _, _, body = raw(server.srv, "GET", "/")
    css = body.decode()
    assert 'name="color-scheme" content="light"' in css and "prefers-color-scheme" not in css

    def lum(hex6):
        c = [int(hex6[i:i + 2], 16) / 255 for i in (0, 2, 4)]
        c = [x / 12.92 if x <= 0.03928 else ((x + 0.055) / 1.055) ** 2.4 for x in c]
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]
    accent = re.search(r"--accent:#([0-9a-f]{6})", css).group(1)
    assert 1.05 / (lum(accent) + 0.05) >= 4.5  # the button's text is white


def test_typing_the_password_signs_in_and_a_wrong_one_says_so(server, monkeypatch):
    monkeypatch.setattr(sessions_page.time, "sleep", lambda s: None)
    form = {"Content-Type": "application/x-www-form-urlencoded"}
    code, h, body = raw(server.srv, "POST", "/login", form, "password=wrong")
    assert code == 401 and "Set-Cookie" not in h and b"That password is not right." in body
    code, h, _ = raw(server.srv, "POST", "/login", form, "password=" + urllib.parse.quote(server.srv.sessions_token))
    assert code == 303 and h["Location"] == "/" and h["Set-Cookie"].startswith("sessions_ui=")


def test_the_shared_password_file_is_the_token_unless_ui_json_names_one(home):
    open(os.environ["SESSIONS_SHARED_TOKEN_FILE"], "w").write("blue river\n")
    path = home.path / "ui.json"
    json.dump({"port": 8123}, open(path, "w"))
    assert sessions_page.ui_token() == "blue river"
    assert "token" not in json.load(open(path))
    json.dump({"token": "x" * 32}, open(path, "w"))
    assert sessions_page.ui_token() == "x" * 32


def test_serving_many_requests_leaves_the_open_descriptor_count_flat(server):
    paths = ["/api/sessions", "/api/profiles", "/", "/app.js", "/app.css", "/nope"]
    fds = lambda: len(os.listdir("/dev/fd"))  # noqa: E731
    for p in paths:
        server(p, raw=True)
    before = fds()
    for _ in range(25):
        for p in paths:
            server(p, raw=True)
    assert fds() <= before + 3, (before, fds())


def test_a_wrong_sign_in_link_shows_the_sign_in_form_and_the_form_stays_light(server):
    for path in ("/login", "/login?t=wrong"):
        code, h, body = raw(server.srv, "GET", path)
        assert code == 401 and "Set-Cookie" not in h and h["Content-Type"].startswith("text/html"), path
        assert b'<form method="post" action="/login">' in body and b"sign-in link" in body, path
    assert b"prefers-color-scheme" not in body and b"color-scheme:light" in body


def test_the_shared_controls_have_a_stylesheet_the_page_links_and_serves(server):
    html = open(os.path.join(UI, "index.html")).read()
    assert '<link rel="stylesheet" href="/kit.css">' in html and server("/kit.css", raw=True)[0] == 200
    css = open(os.path.join(UI, "kit.css")).read()
    for cls in (".dd-menu", ".tgl-track", ".tgl-knob", ".s-seg button", ".dd-btn"):  # what kit.js builds
        assert cls in css, cls


def test_every_stylesheet_rule_the_page_builds_on_is_defined(server):
    css = "".join(server("/" + f, raw=True)[1].decode() for f in ("kit.css", "app.css", "skills.css", "accounts.css", "grid.css"))
    for sel in (".st-bar {", ".tgl {", ".tgl-knob {", ".dd-menu {", ".dd-btn {"):
        assert sel in css, sel
    assert "position: fixed" in css.split(".st-bar {")[1].split("}")[0]
    assert "position: fixed" in css.split(".dd-menu {")[1].split("}")[0]


# ---------------------------------------------------------------- the fixture copy walks a whole Skills save

def skills_op(server, **op):
    return server.post("/api/skills/op", dict(op, machine="this-computer"))


def test_the_fixture_skills_ops_answer_as_the_real_control_does(server):
    change = {"kind": "plugin", "cfg": "~/.claude", "id": "notes@market", "on": False}
    code, prev = skills_op(server, op="preview", changes=[change])
    assert code == 200 and {"token", "items", "files", "settings", "cost", "warnings"} <= set(prev), prev
    assert prev["settings"] and prev["items"] and prev["files"] == []
    assert skills_op(server, op="apply", changes=[change], token="stale")[0] == 400
    code, done = skills_op(server, op="apply", changes=[change], token=prev["token"])
    assert code == 200 and done["all_ok"] is True and [c["ok"] for c in done["confirmed"]] == [True]
    last = server("/api/skills")[1]["machines"][0]["last"]
    assert last["id"] == done["id"] and last["files"] == []
    assert skills_op(server, op="undo", id="c0")[0] == 400
    code, undone = skills_op(server, op="undo", id=done["id"])
    assert code == 200 and undone["confirmed"] == []
    assert server("/api/skills")[1]["machines"][0]["last"] is None


def test_the_fixture_gives_a_skill_file_s_text_and_commits_a_saved_edit(server):
    path = "~/projects/my-env/claude/skills/cleanup/SKILL.md"
    code, got = skills_op(server, op="file", path=path)
    assert code == 200 and got["text"].startswith("---\nname: cleanup\n") and got["base"] and got["repo"]
    assert skills_op(server, op="file", path="~/nope.md")[0] == 400
    change = {"kind": "file", "path": path, "text": got["text"] + "one more line\n", "base": got["base"]}
    prev = skills_op(server, op="preview", changes=[change])[1]
    assert prev["files"][0]["path"] == path and "+one more line" in prev["files"][0]["diff"]
    done = skills_op(server, op="apply", changes=[change], token=prev["token"])[1]
    last = server("/api/skills")[1]["machines"][0]["last"]
    assert last["files"][0]["clean_before"] is True and last["files"][0]["committed"] == ""
    assert skills_op(server, op="commit", id=done["id"], message="two\nlines")[0] == 400
    code, com = skills_op(server, op="commit", id=done["id"], message="cleanup: one more line")
    assert code == 200 and com["commits"][0]["repo"] == got["repo"]
    assert server("/api/skills")[1]["machines"][0]["last"]["files"][0]["committed"]
    assert skills_op(server, op="commit", id=done["id"], message="again")[0] == 400


def test_the_fixture_has_a_plugin_setting_of_every_control_kind():
    src = json.load(open(os.path.join(UI, "fixtures", "skills.json")))["machines"][0]["c"]
    settings = [d for s in src for d in s.get("settings") or []]
    assert any(d["type"] == "boolean" for d in settings)
    assert any(2 <= len(d.get("options") or []) <= 4 for d in settings)
    assert any(len(d.get("options") or []) > 4 for d in settings)
    used = {k for s in src for sk in s["c"] for k in sk.get("uses") or []}
    assert used & {d["key"] for d in settings}


def test_every_shared_control_has_a_style_in_a_stylesheet_the_page_links():
    import re
    html = open(os.path.join(UI, "index.html")).read()
    css = "".join(open(os.path.join(UI, h.lstrip("/"))).read() for h in re.findall(r'<link rel="stylesheet" href="([^"]+)"', html))
    styled = set(re.findall(r"\.([A-Za-z][\w-]*)", css))
    kit = {c for attr in re.findall(r'class: "([^"]*)"', open(os.path.join(UI, "kit.js")).read()) for c in attr.split()}
    # the option buttons and icon buttons of the Skills and Logins tabs use the same shared classes
    used = kit | {"s-seg", "ic-btn"}
    assert used - styled == set()


def test_the_fixture_skills_ops_refuse_what_the_real_control_refuses(server):
    skill = "~/projects/my-env/claude/skills/cleanup"
    for changes in ([], [{"kind": "nope"}], [{"kind": "plugin", "cfg": "~/.claude-none", "id": "notes@market", "on": False}],
                    [{"kind": "file", "path": "~/nope.md", "text": "x"}],
                    [{"kind": "file", "path": "~/projects/my-env/claude/skills/cleanup/SKILL.md"}]):
        assert skills_op(server, op="preview", changes=changes)[0] == 400, changes
    assert skills_op(server, op="nope")[0] == 400
    changes = [{"kind": "description", "skill": skill, "text": "Prune this computer's skills."},
               {"kind": "mode", "cfg": "~/.claude", "skill": skill, "mode": "typed"}]
    prev = skills_op(server, op="preview", changes=changes)[1]
    assert "+description: Prune this computer's skills." in prev["files"][0]["diff"] and len(prev["settings"]) == 1
    done = skills_op(server, op="apply", changes=changes, token=prev["token"])[1]
    for msg in ("", "x" * 201):
        assert skills_op(server, op="commit", id=done["id"], message=msg)[0] == 400
    code, com = skills_op(server, op="commit", id=done["id"], message="cleanup: a shorter description", push=True)
    assert code == 200 and com["commits"][0]["pushed"] is True
    plugin = [{"kind": "plugin", "cfg": "~/.claude", "id": "notes@market", "on": False}]
    done = skills_op(server, op="apply", changes=plugin, token=skills_op(server, op="preview", changes=plugin)[1]["token"])[1]
    assert skills_op(server, op="commit", id=done["id"], message="nothing to commit")[0] == 400
