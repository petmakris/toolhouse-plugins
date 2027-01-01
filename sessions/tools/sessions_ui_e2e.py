"""End-to-end browser check of the sessions page, in Playwright's headless Chromium, against fixture JSON.

The server is this checkout's sessions_page.py with SESSIONS_PAGE_FIXTURES pointing at a scratch copy of
ui/fixtures (sessions.json, profiles.json, start.json, skills.json and accounts.json, the shape `sessions sessions --json` gives), so nothing touches a real session or ~/.claude. A write is recorded in the folder's writes.json
instead of acting. It drives the Sessions view (the first view), Open and its State filter, the Profiles grid (a cell, Save, the
folder menu by mouse and keys, a job folder and a hand-written one), the Skills view (sources, account picker,
reading pane, a plugin's settings, Review and save, Undo, Edit file and Commit), Open's busy state and what it says, a setting's
option words, a staged file edit opened again, read tags under a launch profile, a staged hide in Compare logins,
light also when the system is dark, and 390 px, printing each PASS or FAIL and the computed styles it measured. The
exit code is the number of failures.

    uv run --with playwright python tools/sessions_ui_e2e.py

It needs Playwright's Chromium (`uv run --with playwright python -m playwright install chromium-headless-shell`).
It is not part of the pytest suite, which starts no browser. Screenshots and the scratch folder go to a new temp
folder, printed at the end. SESSIONS_E2E_PORT picks the port (default 8901).
"""
import json
import re
import os
import shutil
import subprocess
import sys
import tempfile
import time
import traceback
import urllib.error
import urllib.request

from playwright.sync_api import sync_playwright, expect

SESSIONS = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
OUT = tempfile.mkdtemp(prefix="sessions-e2e-")
FIX = os.path.join(OUT, "fixtures")
FH = os.path.join(OUT, "home")
PORT = int(os.environ.get("SESSIONS_E2E_PORT", "8901"))
TOKEN = "e2e-token-0123456789abcdefghij"
URL = "http://127.0.0.1:%d" % PORT
SHOTS = os.path.join(OUT, "shots")
ONLY = os.environ.get("SESSIONS_E2E_ONLY", "")  # run only the checks whose name holds this text
results = []


def check(name, fn):
    if ONLY and ONLY not in name:
        return
    try:
        fn()
        results.append((name, True, ""))
        print("PASS  " + name, flush=True)
    except Exception as e:  # noqa: BLE001
        results.append((name, False, str(e)))
        print("FAIL  %s\n      %s" % (name, str(e).splitlines()[0] if str(e) else e), flush=True)
        traceback.print_exc(limit=2)


def writes():
    try:
        return json.load(open(os.path.join(FIX, "writes.json")))
    except OSError:
        return []


def start_server():
    shutil.copytree(os.path.join(SESSIONS, "ui", "fixtures"), FIX)
    os.makedirs(FH, mode=0o700)
    json.dump({"token": TOKEN, "port": PORT}, open(os.path.join(FH, "ui.json"), "w"))
    env = dict(os.environ, SESSIONS_HOME=FH, SESSIONS_PAGE_FIXTURES=FIX, HOME=OUT, SESSIONS_SHARED_TOKEN_FILE=os.path.join(OUT, "none"))
    code = "import sys; sys.path.insert(0, %r); import sessions_page; sessions_page.serve(%d, '127.0.0.1')" % (SESSIONS, PORT)
    proc = subprocess.Popen([sys.executable, "-c", code], env=env, stdout=open(os.path.join(OUT, "server.log"), "w"), stderr=subprocess.STDOUT)
    for _ in range(50):
        try:
            urllib.request.urlopen(URL + "/login?t=x", timeout=1)
        except urllib.error.HTTPError:
            return proc
        except OSError:
            time.sleep(0.2)
    raise SystemExit("the server did not start; see " + os.path.join(OUT, "server.log"))


def edit_fixture(name, fn):
    """Change one fixture file in place, as the real backend's files change under the page; -> a function that puts it back."""
    path = os.path.join(FIX, name)
    with open(path) as f:
        orig = f.read()
    data = json.loads(orig)
    fn(data)
    with open(path, "w") as f:
        json.dump(data, f)

    def back():
        with open(path, "w") as f:
            f.write(orig)
    return back


def contrast(a, b):
    """WCAG contrast ratio of two computed colours ("rgb(r, g, b)")."""
    def lum(c):
        ch = [int(x) / 255 for x in re.findall(r"[\d.]+", c)[:3]]
        ch = [x / 12.92 if x <= 0.03928 else ((x + 0.055) / 1.055) ** 2.4 for x in ch]
        return 0.2126 * ch[0] + 0.7152 * ch[1] + 0.0722 * ch[2]
    la, lb = sorted((lum(a), lum(b)), reverse=True)
    return (la + 0.05) / (lb + 0.05)


def style(page, sel, *props):
    return page.evaluate("([s, ps]) => { const c = getComputedStyle(document.querySelector(s)); return ps.map(p => c[p]); }", [sel, list(props)])


def box(page, sel, i=0):
    return page.evaluate("([s, i]) => { const r = document.querySelectorAll(s)[i].getBoundingClientRect(); return {x: r.x, y: r.y, w: r.width, h: r.height}; }", [sel, i])


def fresh(b, w=1440, h=900, hash_="", **kw):
    """A new signed-in browser context on the page, so a check starts from a clean state."""
    ctx = b.new_context(viewport={"width": w, "height": h}, **kw)
    page = ctx.new_page()
    page.goto(URL + "/login?t=" + TOKEN)
    if hash_:
        page.goto(URL + "/" + hash_)
        page.reload()
    return ctx, page


def edge_cases(b):
    """Inputs at the edges, two tabs on one state, a slow or failed write: each check has its own context."""
    def ck(name, fn):
        check("edge: " + name, fn)  # SESSIONS_E2E_ONLY=edge runs only these

    personal_mail = 'button.g-dot[aria-label^="Mail in personal"]'
    personal_chat = 'button.g-dot[aria-label^="chat in personal"]'

    def grid(page):
        expect(page.locator(".g-table")).to_be_visible()

    def emoji_tile():
        back = edit_fixture("profiles.json", lambda d: d["tools"].append({"id": "~/projects/\U0001F355-skills", "kind": "pluginDir", "label": "\U0001F355-skills", "locked": False}))
        ctx, page = fresh(b, hash_="#profiles")
        try:
            grid(page)
            tile = page.locator(".g-tool", has_text="-skills").locator(".g-tile").inner_text()
            assert tile == "\U0001F355", repr(tile)
        finally:
            ctx.close(); back()
    ck("a tool label that starts with an emoji shows the whole emoji in its tile", emoji_tile)

    def long_label_phone():
        back = edit_fixture("profiles.json", lambda d: d["tools"].append({"id": "mcp__gh", "kind": "mcp", "label": "github-enterprise-internal-knowledge-base", "locked": False}))
        ctx, page = fresh(b, 390, 844, hash_="#profiles")
        try:
            grid(page)
            card = box(page, ".g-card")
            pill = box(page, ".g-ph .g-pill", 0)
            print("      390 px: card right", card["x"] + card["w"], "first profile right", pill["x"] + pill["w"])
            assert pill["x"] + pill["w"] <= card["x"] + card["w"], (pill, card)
            page.evaluate("document.querySelector('.g-card').scrollLeft = 400")
            time.sleep(0.1)
            name = box(page, "th.g-tool", 0)
            assert name["x"] >= card["x"] - 1, ("the tool names scroll away", name, card)
        finally:
            ctx.close(); back()
    ck("on a phone a long tool label leaves the first profile column in view and the names stay put", long_label_phone)

    def one_loose_folder():
        def keep_one(d):
            loose = [f for f in d["folders"] if f["source"]["kind"] == "none"]
            for f in loose[1:]:
                f["source"] = {"kind": "here", "profile": "personal", "from": None, "content": None}
        back = edit_fixture("profiles.json", keep_one)
        ctx, page = fresh(b, hash_="#profiles")
        try:
            grid(page)
            expect(page.locator(".g-loose")).to_have_text(re.compile(r"^1 folder\b"))
        finally:
            ctx.close(); back()
    ck("one folder with no profile is counted in the singular", one_loose_folder)

    def other_tab_save_kept():
        ctx, page = fresh(b, hash_="#profiles")
        back = None
        try:
            grid(page)
            expect(page.locator(personal_mail)).to_have_class(re.compile(r"\boff\b"))
            # another tab turns Mail back on for personal and saves: the profile's file changes under this page
            back = edit_fixture("profiles.json", lambda d: [p.__setitem__("denied", []) for p in d["profiles"] if p["name"] == "personal"])
            page.locator(personal_chat).click()
            page.locator(".g-save .primary").click()
            expect(page.locator(".g-save")).to_have_count(0)
            saved = [w["/api/profiles/save"] for w in writes() if "/api/profiles/save" in w]
            assert saved[-1]["name"] == "personal" and saved[-1]["denied"] == [], saved[-1]
            assert "chat@market" not in saved[-1]["disabledPlugins"], saved[-1]  # chat was off; one click leaves it to the login
        finally:
            ctx.close()
            if back: back()
    ck("Save sends the newest lists with only this page's change on top", other_tab_save_kept)

    def read_again_rebases():
        ctx, page = fresh(b, hash_="#profiles")
        back = None
        try:
            grid(page)
            page.locator(personal_chat).click()
            back = edit_fixture("profiles.json", lambda d: [p.__setitem__("denied", []) for p in d["profiles"] if p["name"] == "personal"])
            page.get_by_role("button", name="Read again").click()
            expect(page.locator(personal_mail)).to_have_class(re.compile(r"\bbase\b"))
            assert page.locator(".g-dot.moved").count() == 1, page.locator(".g-dot.moved").count()
        finally:
            ctx.close()
            if back: back()
    ck("Read again shows the newest lists and keeps only this page's own change", read_again_rebases)

    def slow_move_busy():
        ctx = b.new_context(viewport={"width": 1440, "height": 900})
        ctx.add_init_script("""const f0 = window.fetch; window.fetch = (u, o) => String(u).includes('/api/profiles/folder') ? new Promise((r) => setTimeout(r, 1500)).then(() => f0(u, o)) : f0(u, o);""")
        page = ctx.new_page()
        page.goto(URL + "/login?t=" + TOKEN)
        try:
            page.locator("#tab-profiles").click()
            grid(page)
            page.locator(personal_chat).click()
            page.locator(".g-ph", has_text="personal").locator(".g-chip").first.click()
            page.locator(".g-menu .g-none").click()
            expect(page.locator(".g-save .primary")).to_be_disabled()
            expect(page.locator(personal_chat)).to_be_disabled()
            expect(page.locator(".g-add").first).to_be_disabled()
            expect(page.locator(".g-save .primary")).to_be_enabled(timeout=5000)
        finally:
            ctx.close()
    ck("while a folder moves, Save, the cells and the folder buttons wait", slow_move_busy)

    def failed_move_says_so():
        ctx, page = fresh(b, hash_="#profiles")
        try:
            grid(page)
            page.locator(".g-ph", has_text="personal").locator(".g-chip", has_text="my-env").click()
            ctx.set_offline(True)
            page.locator(".g-menu .g-none").click()
            time.sleep(0.5)
            expect(page.locator("#p-msg")).to_have_class(re.compile(r"\bbad\b"))
            assert "my-env" in page.inner_text("#p-msg"), page.inner_text("#p-msg")
        finally:
            ctx.close()
    ck("a folder move that fails names the folder it did not move", failed_move_says_so)

    def save_during_read():
        ctx, page = fresh(b, hash_="#logins")
        reads = []
        page.on("request", lambda r: reads.append(r.url) if r.url.endswith("/api/accounts") and r.method == "GET" else None)
        delay = os.path.join(FIX, "accounts_delay")
        try:
            expect(page.locator("tr[data-row=wiki] .ac-btn")).to_be_visible(timeout=10000)
            with open(delay, "w") as f:
                f.write("1.5")
            page.wait_for_timeout(200)
            start = len(reads)
            page.locator("#ac-refresh").click()
            page.locator("tr[data-row=wiki] .ac-btn").click()
            page.locator("#ac-menu .ac-mi", has_text="Remove from this login").click()
            page.locator("#ac-save").click()
            page.wait_for_timeout(200)  # Playwright hands over events only while it runs, never in time.sleep
            before = len(reads)  # up to the Read again one
            for _ in range(40):
                if len(reads) > before:
                    break
                page.wait_for_timeout(250)
            assert before == start + 1 and len(reads) > before, ("no read after Save", start, before, len(reads))
        finally:
            os.remove(delay)
            ctx.close()
    ck("a Save made while a read runs is followed by a read", save_during_read)

    def menu_follows_scroll():
        ctx, page = fresh(b, 1440, 500, hash_="#logins")
        try:
            expect(page.locator("tr[data-row=tracker] .ac-btn").first).to_be_visible(timeout=10000)
            page.locator("#ac-only button", has_text="All").click()
            btn = page.locator("tr[data-row=tracker] .ac-btn").first
            btn.click()
            expect(page.locator("#ac-menu")).to_be_visible()
            page.mouse.move(700, 450)
            page.mouse.wheel(0, 250)
            time.sleep(0.4)
            if page.locator("#ac-menu").count():
                m, r = box(page, "#ac-menu"), btn.bounding_box()
                over = m["y"] < r["y"] + r["height"] and m["y"] + m["h"] > r["y"]
                assert not over, ("the menu covers its button", m, r)
                assert abs(m["y"] - (r["y"] + r["height"] + 4)) < 2 or abs(m["y"] + m["h"] - (r["y"] - 4)) < 2, (m, r)
        finally:
            ctx.close()
    ck("the cell menu stays next to its button when the page scrolls", menu_follows_scroll)

    def sign_in_edge():
        for scheme in ("light", "dark"):
            ctx = b.new_context(viewport={"width": 390, "height": 700}, color_scheme=scheme)
            page = ctx.new_page()
            try:
                page.goto(URL + "/")
                page.locator("h1").click()
                edge, card = style(page, "#pw", "borderTopColor")[0], style(page, "form", "backgroundColor")[0]
                ratio = contrast(edge, card)
                print("      sign-in field edge %s: %.2f:1" % (scheme, ratio))
                assert ratio >= 3, (scheme, edge, card, ratio)
            finally:
                ctx.close()
    ck("the sign-in field's edge stands 3:1 from the card, also when the system is dark", sign_in_edge)

    def messages_name_the_session():
        ctx, page = fresh(b)
        try:
            page.locator('[data-open="3c5d7e22"]').click()
            expect(page.locator("#s-msg")).to_contain_text("today-abc-195")
            opened = page.inner_text("#s-msg")
            page.route("**/api/open", lambda r: r.fulfill(status=200, content_type="application/json",
                                                           body=json.dumps({"action": "focused", "id": "2b4c8d11", "label": "today-abc-250"})))
            page.locator('[data-open="2b4c8d11"]').click()
            expect(page.locator("#s-msg")).to_contain_text("today-abc-250")
            assert page.inner_text("#s-msg").split()[0] != opened.split()[0], (opened, page.inner_text("#s-msg"))
            page.locator('[data-stop="2b4c8d11"]').click()
            page.locator('[data-stop="2b4c8d11"]').click()
            expect(page.locator("#s-msg")).to_contain_text("today-abc-250")
        finally:
            ctx.close()
    ck("Open and Stop name the session by the name its row shows, and Open says when it only focused", messages_name_the_session)

    def message_keeps_rows():
        ctx, page = fresh(b, 1280, 800)
        try:
            y0 = box(page, '[data-open="3c5d7e22"]')["y"]
            page.locator('[data-open="3c5d7e22"]').click()
            expect(page.locator("#s-msg")).to_have_class(re.compile(r"\bon\b"))
            y1 = box(page, '[data-open="3c5d7e22"]')["y"]
            assert abs(y1 - y0) < 1, (y0, y1)
            page.set_viewport_size({"width": 390, "height": 844})
            y0 = box(page, '[data-open="3c5d7e22"]')["y"]
            page.locator('[data-open="4d6e6f33"]').click()
            time.sleep(0.3)
            assert abs(box(page, '[data-open="3c5d7e22"]')["y"] - y0) < 1
        finally:
            ctx.close()
    ck("a message over the Sessions list leaves the rows where they are", message_keeps_rows)

    def armed_stop_disarms():
        ctx, page = fresh(b)
        stop = '[data-stop="4d6e6f33"]'
        try:
            n = len(writes())
            for undo in (lambda: page.keyboard.press("Escape"), lambda: page.mouse.click(5, 700),
                         lambda: (page.locator("#tab-profiles").click(), page.locator("#tab-sessions").click())):
                page.locator(stop).click()
                expect(page.locator(stop)).to_have_class(re.compile(r"\bconfirming\b"))
                undo()
                expect(page.locator(stop)).not_to_have_class(re.compile(r"\bconfirming\b"))
            page.locator(stop).click()
            expect(page.locator(stop)).not_to_have_class(re.compile(r"\bconfirming\b"), timeout=8000)
            page.locator(stop).click()
            assert [w for w in writes()[n:] if "stop" in w] == [], writes()[n:]
        finally:
            ctx.close()
    ck("an armed Stop disarms on Escape, a click elsewhere, a tab switch and after a few seconds", armed_stop_disarms)

    def keyboard_stop():
        ctx, page = fresh(b)
        try:
            n = len(writes())
            page.locator('[data-stop="4d6e6f33"]').focus()
            page.keyboard.press("Enter")
            page.keyboard.press("Enter")
            page.wait_for_timeout(300)
            assert {"stop": "4d6e6f33"} in writes()[n:], writes()[n:]
        finally:
            ctx.close()
    ck("Stop is confirmed from the keyboard with a second Enter", keyboard_stop)

    def printed_whole():
        ctx, page = fresh(b, 390, 844)
        try:
            cmd = "cd /home/me/work/abc-195 && CLAUDE_CONFIG_DIR=/home/me/.claude-work claude attach 3c5d7e22"
            page.route("**/api/open", lambda r: r.fulfill(status=200, content_type="application/json",
                                                           body=json.dumps({"action": "printed", "id": "3c5d7e22", "label": "x", "command": cmd})))
            page.locator('[data-open="3c5d7e22"]').click()
            expect(page.locator("#s-msg")).to_contain_text("claude attach")
            cut = page.evaluate("(() => { const n = document.getElementById('s-msg'); return n.scrollWidth > n.clientWidth + 1; })()")
            assert not cut, "the command is cut"
        finally:
            ctx.close()
    ck("a command to run is shown whole", printed_whole)

    def tools_error_keeps_cells():
        ctx, page = fresh(b, hash_="#profiles")
        back = None
        try:
            grid(page)
            page.locator('button.g-dot[aria-label^="Mail in job"]').click()
            def failed_list(d):
                d["tools"] = [t for t in d["tools"] if t["kind"] != "mcp"]
                d["toolsError"] = "claude mcp list did not answer"
            back = edit_fixture("profiles.json", failed_list)
            page.get_by_role("button", name="Read again").click()
            page.wait_for_timeout(400)
            page.locator(".g-save .primary").click() if page.locator(".g-save").count() else None
            page.wait_for_timeout(400)
            saved = [w for w in writes() if "/api/profiles/save" in w and w["/api/profiles/save"]["name"] == "job"]
            expect(page.locator("#p-msg")).to_have_class(re.compile(r"\bbad\b"))
            back(); back = None
            page.get_by_role("button", name="Read again").click()
            expect(page.locator('button.g-dot[aria-label^="Mail in job"]')).to_have_class(re.compile(r"\bmoved\b"))
        finally:
            ctx.close()
            if back: back()
    ck("a change to a connector stays when the tool list cannot be read", tools_error_keeps_cells)

    with open(os.path.join(FIX, "profiles.json")) as f:
        STALE = json.load(f)

    def late_read_dropped():
        ctx, page = fresh(b, hash_="#profiles")
        back = None
        try:
            grid(page)
            back = edit_fixture("profiles.json", lambda d: [p.__setitem__("denied", []) for p in d["profiles"] if p["name"] == "personal"])
            # the next read of the profiles answers 1.5 s late, with the lists from before the edit
            page.evaluate("""(stale) => { const f0 = window.fetch; let first = true;
              window.fetch = (u, o) => { if (first && String(u).startsWith('/api/profiles')) { first = false;
                return new Promise((r) => setTimeout(r, 1500)).then(() => new Response(stale, { status: 200, headers: { 'Content-Type': 'application/json' } })); }
                return f0(u, o); }; }""", json.dumps(STALE))
            page.evaluate("window.dispatchEvent(new Event('focus'))")
            page.wait_for_timeout(100)
            page.get_by_role("button", name="Read again").click()
            page.wait_for_timeout(2500)
            expect(page.locator(personal_mail)).to_have_class(re.compile(r"\bbase\b"))
        finally:
            ctx.close()
            if back: back()
    ck("a read that answers after a newer one is dropped", late_read_dropped)

    def redraw_keeps_place():
        wide = lambda d: d["profiles"].extend({"name": "extra%d" % i, "repo": "~/projects/my-env", "pluginDirs": [], "denied": [], "disabledPlugins": []} for i in range(4))
        back = edit_fixture("profiles.json", wide)
        ctx, page = fresh(b, 390, 844, hash_="#profiles")
        try:
            grid(page)
            page.evaluate("document.querySelector('.g-card').scrollLeft = 120")
            left = page.evaluate("document.querySelector('.g-card').scrollLeft")
            page.evaluate("window.dispatchEvent(new Event('focus'))")
            page.wait_for_timeout(500)
            assert left > 0 and page.evaluate("document.querySelector('.g-card').scrollLeft") == left, left
            page.locator(personal_chat).focus()
            page.keyboard.press("Enter")
            got = page.evaluate("document.activeElement.getAttribute('aria-label') || ''")
            assert got.startswith("chat in personal"), got
        finally:
            ctx.close(); back()
    ck("a redraw of the grid keeps its sideways scroll and the focused cell", redraw_keeps_place)


def main():
    proc = start_server()
    os.makedirs(SHOTS)
    try:
        with sync_playwright() as p:
            b = p.chromium.launch()
            ctx = b.new_context(viewport={"width": 1440, "height": 900}, color_scheme="light")
            page = ctx.new_page()
            errors, hosts = [], set()
            page.on("console", lambda m: errors.append(m.text) if m.type == "error" else None)
            page.on("pageerror", lambda e: errors.append(str(e)))
            page.on("request", lambda r: hosts.add(r.url.split("/")[2]) if r.url.startswith("http") else None)
            page.goto(URL + "/login?t=" + TOKEN)
            expect(page.locator("#s-rows .s-row")).to_have_count(6)

            def sessions_first():
                expect(page.locator("#tab-sessions")).to_have_attribute("aria-selected", "true")
                expect(page.locator("#view-sessions")).to_be_visible()
                assert page.locator("#tab-clusters").count() == 0
                for word in ("Message all", "Collect reports", "Add member", "Cluster"):
                    assert word not in page.content(), word
                assert "machine" not in page.inner_text("body").lower()
            check("the Sessions view is first, with six rows and no cluster column", sessions_first)

            def aligned():
                heads = page.evaluate("() => [...document.querySelectorAll('.s-head > span')].map(s => Math.round(s.getBoundingClientRect().x))")
                for row in range(6):
                    xs = page.evaluate("(i) => [...document.querySelectorAll('.s-row')[i].children].map(s => Math.round(s.getBoundingClientRect().x))", row)
                    assert xs == heads, (row, xs, heads)
                print("      column x:", heads)
            check("every row's columns line up under the header", aligned)

            def opens():
                page.locator('[data-open="4d6e6f33"]').click()
                expect(page.locator("#s-msg")).to_have_class("toast on")
                assert {"open": "4d6e6f33"} in writes(), writes()
            check("Open posts the session id, never a command", opens)

            def light_styles():
                card = style(page, ".card", "backgroundColor", "color")
                body = style(page, "body", "backgroundImage", "backgroundColor")
                print("      light: card", card, "body bg", [v[:60] for v in body])
                assert body[0] != "none", "no backdrop on body"
            check("light: the body sits on the backdrop", light_styles)

            def sessions():
                page.locator("#tab-sessions").click()
                expect(page.locator("#view-sessions")).to_be_visible()
                expect(page.locator(".s-row")).to_have_count(6)
                names = page.locator(".s-row .s-name").all_inner_texts()
                assert "notes" in names, names
                assert page.locator("#s-filter button").count() >= 3
                page.locator("#s-filter button", has_text="idle").click()
                expect(page.locator(".s-row")).to_have_count(2)
                page.locator("#s-filter button", has_text="All").click()
                expect(page.locator(".s-row")).to_have_count(6)
                assert page.locator("select").count() == 0
            check("Sessions lists the live rows with one State filter and no native select", sessions)

            def stop_needs_confirm():
                btn = page.locator('[data-stop="1f3a9c02"]')
                btn.click()
                assert not [w for w in writes() if "stop" in w], writes()
                expect(btn).to_have_text("Confirm")
                btn.click()
                time.sleep(0.3)
                assert {"stop": "1f3a9c02"} in writes(), writes()
            check("Stop asks twice and posts only the id", stop_needs_confirm)

            def profiles_grid():
                page.locator("#tab-profiles").click()
                expect(page.locator("#view-profiles")).to_be_visible()
                expect(page.locator(".g-table")).to_be_visible()
                heads = page.locator(".g-ph .g-pill").all_inner_texts()
                assert heads[-1] == "job" and "personal" in heads, heads
                assert page.locator(".g-save").count() == 0, "a change is staged on load"
                expect(page.locator(".g-ph", has_text="personal").locator(".g-chip", has_text="my-env")).to_be_visible()
                page.screenshot(path=os.path.join(SHOTS, "profiles.png"), full_page=True)
            check("Profiles is one grid: tools down the side, profiles across, folders under each profile", profiles_grid)

            def grid_cell_saves():
                row = page.locator(".g-table tr", has=page.locator(".g-tool", has_text="notes"))
                dot = row.locator(".g-dot").last  # the job column comes last
                before = dot.get_attribute("class")
                dot.click()
                expect(page.locator(".g-save")).to_contain_text("Save 1 change")
                page.locator(".g-save button", has_text="Undo").click()
                expect(page.locator(".g-save")).to_have_count(0)
                assert row.locator(".g-dot").last.get_attribute("class") == before
                row.locator(".g-dot").last.click()
                page.locator(".g-save .primary").click()
                time.sleep(0.4)
                saved = [w for w in writes() if "/api/profiles/save" in w]
                assert saved and saved[-1]["/api/profiles/save"]["name"] == "job", writes()
                assert set(saved[-1]["/api/profiles/save"]) == {"name", "denied", "disabledPlugins", "enabledPlugins", "pluginDirs"}, saved
            check("a cell stages a change, Undo drops it, Save posts the profile's lists through /api/profiles/save", grid_cell_saves)

            def grid_folder_moves():
                page.locator(".g-ph", has_text="personal").locator(".g-add").click()
                item = page.locator(".g-menu .g-mi", has_text="~/projects/shop").first
                expect(item).to_be_visible()
                item.click()
                time.sleep(0.3)
                got = [w for w in writes() if "/api/profiles/folder" in w]
                assert got and got[-1]["/api/profiles/folder"]["profile"] == "personal", writes()
                assert got[-1]["/api/profiles/folder"]["folder"].endswith("/projects/shop"), got
            check("the + under a profile lists folders with none and moves one there", grid_folder_moves)

            def grid_menu_keys():
                plus = page.locator(".g-ph", has_text="personal").locator(".g-add")
                plus.focus()
                page.keyboard.press("Enter")
                items = page.locator(".g-menu [role=menuitem]")
                expect(items.first).to_be_focused()
                page.keyboard.press("ArrowDown")
                expect(items.nth(1)).to_be_focused()
                page.keyboard.press("End")
                expect(items.last).to_be_focused()
                page.keyboard.press("ArrowDown")  # wraps to the first
                expect(items.first).to_be_focused()
                page.keyboard.press("ArrowUp")
                expect(items.last).to_be_focused()
                page.keyboard.press("Escape")
                expect(page.locator(".g-menu")).to_have_count(0)
                expect(plus).to_be_focused()
                plus.focus()
                page.keyboard.press("Enter")
                page.keyboard.press("Tab")  # Tab leaves the menu, and the menu goes
                expect(page.locator(".g-menu")).to_have_count(0)
                chip = page.locator(".g-ph", has_text="personal").locator(".g-chip", has_text="blog").first
                chip.focus()
                page.keyboard.press("Enter")
                page.keyboard.press("Enter")  # the first profile it can move to
                expect(page.locator(".g-menu")).to_have_count(0)
                page.wait_for_function("document.activeElement.matches('.g-chip, .g-add')", timeout=3000)  # after the grid is drawn again
            check("the folder menu moves by arrow keys, and Escape closes it with focus back on +", grid_menu_keys)

            def grid_job_and_custom_folders():
                path = os.path.join(FIX, "profiles.json")
                keep = open(path).read()
                data = json.loads(keep)
                for f in data["folders"]:
                    if f["display"] == "~/projects/shop":
                        f["source"] = {"kind": "here", "profile": "job", "from": None, "content": "profile job\n"}
                    if f["display"] == "~/projects/blog-drafts":
                        f["source"] = {"kind": "custom", "profile": None, "from": None, "content": "profile personal\nexport FOO=1\n"}
                json.dump(data, open(path, "w"))
                try:
                    page.locator(".g-top button[aria-label='Read again']").click()
                    job = page.locator(".g-ph", has_text="job")
                    expect(job.locator(".g-chip", has_text="shop")).to_be_visible()
                    job.locator(".g-chip", has_text="shop").click()
                    expect(page.locator(".g-menu [role=menuitem]", has_text="personal")).to_be_visible()
                    page.keyboard.press("Escape")
                    expect(page.locator(".g-fixed .g-chip", has_text="blog-drafts")).to_be_visible()
                    page.locator(".g-ph", has_text="personal").locator(".g-add").click()
                    assert "blog-drafts" not in page.inner_text(".g-menu")  # the page never rewrites a hand-written file
                    page.keyboard.press("Escape")
                finally:
                    open(path, "w").write(keep)
                    page.locator(".g-top button[aria-label='Read again']").click()
            check("a folder set to the job profile is a chip under job, and a hand-written one is listed", grid_job_and_custom_folders)
            def grid_keeps_focus():
                page.locator("#tab-profiles").click()
                cell = page.locator('.g-dot[aria-label^="notes in personal"]')
                cell.focus()
                page.keyboard.press("Enter")
                got = page.evaluate("() => document.activeElement && document.activeElement.getAttribute('aria-label')")
                assert got and got.startswith("notes in personal"), got
                page.locator(".g-save button", has_text="Undo").click()
            check("Profiles: a keyboard change keeps focus on the cell it changed", grid_keeps_focus)

            def grid_one_refused_save_does_not_stop_the_others():
                page.route("**/api/profiles/save", lambda r: r.fulfill(status=400, content_type="application/json", body='{"error":"refused for a test"}')
                           if '"job"' in (r.request.post_data or "") else r.continue_())
                try:
                    n0 = len([w for w in writes() if "/api/profiles/save" in w])
                    page.locator('.g-dot[aria-label^="notes in job"]').click()
                    page.locator('.g-dot[aria-label^="notes in personal"]').click()
                    page.locator(".g-save .primary").click()
                    expect(page.locator("#p-msg")).to_contain_text("job")
                    msg = page.inner_text("#p-msg")
                    assert "personal" in msg and "refused for a test" in msg, msg
                    names = [w["/api/profiles/save"]["name"] for w in writes() if "/api/profiles/save" in w][n0:]
                    assert names == ["personal"], names
                    expect(page.locator(".g-save")).to_contain_text("Save 1 change")
                finally:
                    page.unroute("**/api/profiles/save")
                    errors[:] = [e for e in errors if "status of 400" not in e]  # the refusal above is this check's own
                    page.locator(".g-save button", has_text="Undo").click()
            check("Profiles: a refused profile names itself and the other profiles of the same Save are still saved", grid_one_refused_save_does_not_stop_the_others)

            def skills():
                page.locator("#tab-skills").click()
                expect(page.locator("#view-skills")).to_be_visible()
                expect(page.locator("#sk-tree .sk-row.k-source").first).to_be_visible()
                text = page.inner_text("#sk-tree")
                assert "notes" not in text, "an installed copy shows only under All sources"
                page.locator("#sk-mine button", has_text="All sources").click()
                text = page.inner_text("#sk-tree")
                for want in ("notes", "my-env", "Your skills"):
                    assert want in text, (want, text)
                expect(page.locator("#sk-acct .dd-btn")).to_contain_text("~/.claude")
                assert page.locator("#sk-machine").is_hidden()
                assert "Ask Claude" not in page.content()
                page.locator("#sk-tree .sk-row", has_text="house-style").first.click()
                expect(page.locator("#sk-pane")).to_contain_text("house-style")
                page.screenshot(path=os.path.join(SHOTS, "skills.png"), full_page=True)
            check("Skills shows this computer's sources, the account picker and a reading pane, with no Ask", skills)

            def skills_preview():
                rows = page.locator("#sk-tree .sk-row.k-source", has_text="notes")
                tg = rows.first.locator(".tgl")
                if tg.count() == 0:
                    raise AssertionError("no switch on the notes row")
                tg.first.click()
                expect(page.locator("#sk-pend")).to_be_visible()
                time.sleep(0.4)
                ops = [w["skills_op"] for w in writes() if "skills_op" in w]
                assert ops and ops[-1]["op"] == "preview" and ops[-1]["changes"][0]["kind"] == "plugin", ops
            check("a plugin switch in Skills stages a change and asks for a preview first", skills_preview)

            def skills_controls_styled():
                page.locator("#sk-tree .sk-row.k-source", has_text="notes").first.click()
                seg = "#sk-pane .s-seg"
                expect(page.locator(seg).first).to_be_visible()
                on = style(page, seg + " button[aria-pressed=true]", "backgroundColor", "color")
                off = style(page, seg + " button[aria-pressed=false]", "backgroundColor", "color")
                assert on != off, (on, off)
                t_on = style(page, ".tgl[aria-checked=true] .tgl-track", "backgroundColor", "width")
                t_off = style(page, ".tgl[aria-checked=false] .tgl-track", "backgroundColor", "width")
                assert t_on[0] != t_off[0] and t_on[1] == "36px", (t_on, t_off)
                dd = page.locator("#sk-pane .dd-btn", has_text="en").first
                dd.click()
                menu = page.locator("#sk-pane .dd-menu:not([hidden]), body > .dd-menu:not([hidden])").first
                expect(menu).to_be_visible()
                assert menu.evaluate("m => getComputedStyle(m).position") == "fixed"
                assert menu.evaluate("m => getComputedStyle(m).listStyleType") == "none"
                page.keyboard.press("Escape")
            check("a plugin's settings show which value is on: option buttons, switches and the drop-down keep their styles", skills_controls_styled)

            def skills_save_walk():
                page.locator("#sk-pane .s-seg button", has_text="long").first.click()
                page.locator("button", has_text="Review and save").click()
                dlg = page.locator("dialog[open]")
                expect(dlg).to_be_visible()
                expect(dlg.locator(".sk-diff").first).to_be_visible()
                dlg.locator("button", has_text="Save").click()
                expect(page.locator("#sk-done")).to_be_visible()
                expect(page.locator("#sk-done button", has_text="Undo")).to_be_visible()
                ops = [w["skills_op"] for w in writes() if "skills_op" in w]
                assert ops[-1]["op"] == "apply" and {c["kind"] for c in ops[-1]["changes"]} == {"plugin", "setting"}, ops[-1]
                page.locator("#sk-done button", has_text="Undo").click()
                expect(page.locator("#sk-done button", has_text="Undo")).to_have_count(0)
            check("Review and save opens the diff, Save applies it, and Undo puts it back", skills_save_walk)

            def skills_edit_file_commit():
                page.locator("#sk-tree .sk-row", has_text="cleanup").first.click()
                page.locator("button", has_text="Open skills").click()
                page.locator("#sk-tree .sk-row", has_text="cleanup").first.locator("xpath=following-sibling::*[contains(@class, 'k-file')][1]").click()
                page.locator("#sk-pane button", has_text="Edit file").click()
                ta = page.locator("#sk-pane textarea")
                assert ta.input_value().startswith("---\nname: cleanup"), ta.input_value()[:40]
                ta.fill(ta.input_value() + "one more line\n")
                page.locator("#sk-pane button", has_text="Stage change").click()
                page.locator("button", has_text="Review and save").click()
                page.locator("dialog[open] button", has_text="Save").click()
                commit = page.locator("#sk-done button", has_text="Commit").first
                expect(commit).to_be_visible()
            check("Edit file opens the file's text, and a saved edit offers Commit", skills_edit_file_commit)

            def accounts():
                tabs = page.locator(".tabs [role=tab]").all_inner_texts()
                assert tabs.index("Compare logins") == tabs.index("Profiles") + 1, tabs
                page.locator("#tab-logins").click()
                expect(page.locator("#ac-mcp table")).to_be_visible()
                assert "#logins" in page.url, page.url
                # one purpose: the grid and its filters, nothing else
                cards = page.eval_on_selector_all("#view-logins section.card", "els => els.map(e => e.id)")
                assert cards == ["ac-card"], cards
                assert page.locator("#view-logins .dim, .ac-legend, .lg-map").count() == 0, "helper text on the grid"
                expect(page.locator("#ac-only button[aria-pressed=true]")).to_contain_text("Differences")
                heads = page.locator("#ac-mcp thead th").all_inner_texts()
                assert [h.strip() for h in heads] == ["", "@main", "@second", "@work", "~/.claude-spare"], heads
                tip = page.get_attribute("#ac-mcp thead th:nth-child(4)", "title")
                assert "~/.claude-work" in tip and "The work login." in tip, tip
                # a cell is an icon; its word is the tooltip and the accessible name
                cell = page.locator("#ac-mcp tr[data-row=browser] td").nth(0).locator(".ac-ic")
                assert cell.get_attribute("aria-label") == "connected" and cell.locator("svg").count() == 1 and cell.inner_text().strip() == ""
                assert page.locator("#ac-mcp tr[data-row=browser] td").nth(1).locator("button.ac-ic").get_attribute("aria-label").startswith("needs sign-in")
                assert page.locator("#ac-mcp tr.ac-diff").count() == 0, "under Differences every row differs, so none is tinted"
                expect(page.locator("#ac-groups button[data-group=plugin] .ac-n")).to_have_text("3")
                page.locator("#ac-only button", has_text="All").click()
                page.locator("#ac-groups button", has_text="Plugins").click()
                row = page.locator("#ac-plugin tbody tr", has_text="lint")
                assert [c.get_attribute("aria-label") for c in row.locator(".ac-ic").all()] == ["off", "off", "on", "not installed"], row.inner_html()
                page.locator("#ac-groups button", has_text="Skills").click()
                assert page.locator("#ac-skill tbody tr:not(.ac-diff)").count() >= 1
                page.locator("#ac-groups button", has_text="MCP servers").click()
                page.locator("#ac-only button", has_text="Needs attention").click()
                assert page.locator("#ac-groups button[data-group=plugin]").is_disabled()
                page.screenshot(path=os.path.join(SHOTS, "accounts.png"), full_page=True)
            check("Compare logins is the grid and its filters only, each cell an icon with its word as tooltip", accounts)

            def cleanups():
                # a label's menu: the recommended action first, its reason only as a tooltip
                page.locator("tr[data-row=wiki] .ac-btn").click()
                first = page.locator("#ac-menu .ac-mi").first
                expect(first).to_contain_text("Remove from this login")
                expect(first.locator(".ac-rec")).to_have_attribute("title", re.compile("It gives no tools"))
                first.click()
                expect(page.locator("tr[data-row=wiki] .ac-staged")).to_have_text("will remove")
                page.locator("tr[data-row=wiki] .ac-staged").click()  # pressed again: taken back
                expect(page.locator("tr[data-row=wiki] .ac-staged")).to_have_count(0)
                expect(page.locator("#ac-bar")).to_have_count(0)
                page.locator("tr[data-row=wiki] .ac-btn").click()
                page.locator("#ac-menu .ac-mi").first.click()
                page.locator("tr[data-row=ide] .ac-btn").click()
                expect(page.locator("#ac-menu .ac-info")).to_contain_text("Runs on this computer")
                page.keyboard.press("Escape")
                expect(page.locator("#ac-menu")).to_have_count(0)
                page.locator("tr[data-row=tracker] .ac-btn").first.click()
                expect(page.locator("#ac-menu .ac-mi").first).to_contain_text("Sign in")
                page.locator("#ac-menu .ac-mi").first.click()
                expect(page.locator("#ac-menu .ac-how")).to_contain_text("Type /mcp, pick tracker")
                assert not [w for w in writes() if "/api/accounts/save" in w], writes()  # sign-in only shows steps
                page.keyboard.press("Escape")
                page.locator("#ac-only button", has_text="Hidden").click()
                page.locator("tr[data-row='claude.ai Old'] .ac-btn").click()
                page.locator("#ac-menu .ac-mi", has_text="Show again").click()
                expect(page.locator("tr[data-row='claude.ai Old'] .ac-staged")).to_have_text("will show again")
                bar = page.inner_text("#ac-bar")
                assert "2 changes" in bar and "Show in profile personal: claude.ai Old" in bar and "Remove wiki from @work" in bar, bar
                assert "Undo after Save" not in bar and "deniedMcpServers" not in bar and "Nothing is written" not in bar, bar
                page.screenshot(path=os.path.join(SHOTS, "accounts-staged.png"), full_page=False)
                page.locator("#ac-save").click()
                time.sleep(0.5)
                got = [w["/api/accounts/save"] for w in writes() if "/api/accounts/save" in w]
                assert got and sorted(got[-1]["changes"], key=lambda c: c["kind"]) == [
                    {"kind": "remove", "login": "~/.claude-work", "server": "wiki"},
                    {"kind": "show", "profile": "personal", "server": "claude.ai Old"}], got
                expect(page.locator("#ac-bar")).to_have_count(0)
                page.locator("#tab-skills").click()
                expect(page.locator("#sk-main")).to_be_visible()
                page.goto(URL + "/#accounts")  # an older link to the comparison
                expect(page.locator("#view-logins")).to_be_visible()
            check("A label's menu stages a change, sign-in only shows steps, Show again undoes a hide, Save sends only names", cleanups)

            def last_reading():
                # A new page has no reading yet: it shows the saved one at once and spins the refresh icon, then the live one.
                last = json.load(open(os.path.join(FIX, "accounts.json")))
                last["readAt"] = time.time() - 600
                last["commands"] = dict(last["commands"], **{"~/.claude-work": "@saved"})
                json.dump(last, open(os.path.join(FIX, "accounts_last.json"), "w"))
                open(os.path.join(FIX, "accounts_delay"), "w").write("3")
                try:
                    p2 = ctx.new_page()
                    p2.goto(URL + "/#logins")
                    expect(p2.locator("#ac-mcp thead")).to_contain_text("@saved", timeout=2000)
                    expect(p2.locator("#ac-refresh.ac-busy")).to_have_count(1)
                    expect(p2.locator("#ac-mcp thead")).to_contain_text("@work", timeout=8000)
                    expect(p2.locator("#ac-refresh.ac-busy")).to_have_count(0)
                    p2.close()
                finally:
                    os.remove(os.path.join(FIX, "accounts_last.json"))
                    os.remove(os.path.join(FIX, "accounts_delay"))
            check("Compare logins shows the saved last reading at once with a spinning refresh, then the live reading", last_reading)

            def logins_unknown_says_why():
                d = json.load(open(os.path.join(FIX, "accounts.json")))
                for a in d["accounts"]:
                    if a["name"] == "~/.claude-spare":
                        a["bad"] = "claude failed"
                ctx.route("**/api/accounts", lambda r: r.fulfill(json=d))
                try:
                    p2 = ctx.new_page()
                    p2.goto(URL + "/#logins")
                    p2.locator("#ac-only button", has_text="All").click()
                    expect(p2.locator("#ac-mcp thead")).to_contain_text("spare")
                    head = p2.locator("#ac-mcp thead th", has_text="spare").get_attribute("title")
                    assert "claude failed" in head and "Read again" in head, head
                    unk = p2.locator('#ac-mcp .ac-ic[aria-label="unknown"]').first.get_attribute("title")
                    assert unk.startswith("unknown: ") and "Read again" in unk, unk
                    p2.close()
                finally:
                    ctx.unroute("**/api/accounts")
            check("Compare logins: a login whose read failed says so in its column head and its unknown cells", logins_unknown_says_why)

            def logins_failed_read_keeps_its_note():
                last = json.load(open(os.path.join(FIX, "accounts.json")))
                last["readAt"] = time.time() - 600
                json.dump(last, open(os.path.join(FIX, "accounts_last.json"), "w"))
                ctx.route("**/api/accounts", lambda r: r.fulfill(status=500, content_type="application/json", body='{"error":"boom"}'))
                try:
                    p2 = ctx.new_page()
                    p2.goto(URL + "/#logins")
                    expect(p2.locator("#ac-notes")).to_contain_text("boom")
                    p2.locator("#ac-only button", has_text="All").click()
                    note = p2.inner_text("#ac-notes")
                    assert "boom" in note and "10 minutes ago" in note, note
                    p2.close()
                finally:
                    ctx.unroute("**/api/accounts")
                    os.remove(os.path.join(FIX, "accounts_last.json"))
            check("Compare logins: after a failed read the old rows carry the error and their age through a filter click", logins_failed_read_keeps_its_note)

            def skills_search_opens_a_hit():
                page.locator("#tab-skills").click()
                page.locator("#sk-mine button", has_text="All sources").click()
                page.fill("#sk-q", "verification")
                time.sleep(0.5)  # the search waits 150 ms after the last key
                closed = page.locator('#sk-tree .sk-row.k-skill[aria-expanded="false"]')
                expect(closed.first).to_be_visible()
                before = page.locator("#sk-tree .sk-row").count()
                name = closed.first.get_attribute("data-id")
                closed.first.locator(".sk-chev").click()
                row = page.locator('#sk-tree .sk-row[data-id="%s"]' % name)
                assert row.get_attribute("aria-expanded") == "true", row.get_attribute("aria-expanded")
                assert page.locator("#sk-tree .sk-row").count() > before, "the files of the hit did not show"
                page.fill("#sk-q", "")
            check("Skills: a skill found by search opens to its files, and the row says whether it is open", skills_search_opens_a_hit)

            def skills_when_read_tag_is_whole():
                page.locator("#tab-skills").click()
                page.locator("#sk-mine button", has_text="All sources").click()
                clipped = page.evaluate("() => [...document.querySelectorAll('#sk-tree .sk-row .sk-read .sk-tag')].filter(t => t.scrollWidth > t.clientWidth + 1).map(t => t.textContent)")
                assert clipped == [], clipped
            check("Skills: no When read tag is cut", skills_when_read_tag_is_whole)

            def dark():
                page.emulate_media(color_scheme="dark")
                page.locator("#tab-sessions").click()
                card = style(page, ".card", "backgroundColor", "color")
                body = style(page, "body", "backgroundImage", "backgroundColor")
                print("      dark system: card", card, "body bg", [v[:60] for v in body])
                assert card[0] == "rgb(255, 255, 255)", card
                page.screenshot(path=os.path.join(SHOTS, "sessions-dark.png"), full_page=True)
            check("dark system: the page stays light", dark)

            def phone():
                page.emulate_media(color_scheme="light")
                page.set_viewport_size({"width": 390, "height": 844})
                time.sleep(0.2)
                assert page.evaluate("document.documentElement.scrollWidth") <= 390, "sideways scroll"
                page.locator("#tab-sessions").click()
                assert page.evaluate("document.documentElement.scrollWidth") <= 390, "sideways scroll in Sessions"
                hs = [box(page, "#s-rows [data-open]", i)["h"] for i in range(6)] + [box(page, ".tabs button")["h"]]
                print("      390 px target heights:", hs)
                assert min(hs) >= 44, hs
                page.screenshot(path=os.path.join(SHOTS, "sessions-390.png"), full_page=True)
                for tab in ("profiles", "skills"):
                    page.locator("#tab-" + tab).click()
                    time.sleep(0.3)
                    assert page.evaluate("document.documentElement.scrollWidth") <= 390, "sideways scroll in " + tab
                    page.screenshot(path=os.path.join(SHOTS, tab + "-390.png"), full_page=True)
                page.set_viewport_size({"width": 390, "height": 700})
                path = os.path.join(FIX, "profiles.json")
                keep = open(path).read()
                data = json.loads(keep)
                data["folders"] += [{"path": "/home/me/projects/f%d-with-a-rather-long-name-for-the-menu" % i, "display": "~/projects/f%d-with-a-rather-long-name-for-the-menu" % i,
                                     "sessions": 10 + i, "lastUsed": 1765000000.0, "source": {"kind": "none", "profile": None, "from": None, "content": None}} for i in range(60)]
                json.dump(data, open(path, "w"))
                try:
                    page.locator("#tab-profiles").click()
                    page.locator(".g-top button[aria-label='Read again']").click()
                    page.locator(".g-ph", has_text="personal").locator(".g-add").click()
                    m = box(page, ".g-menu")
                    ns = [box(page, ".g-menu .g-n", i)["h"] for i in range(page.locator(".g-menu .g-n").count())]
                    print("      390 px folder menu:", m, "count heights", sorted(set(ns)))
                    assert m["x"] >= 8 and m["x"] + m["w"] <= 390 - 8, m
                    assert max(ns) <= 20, ns
                    page.screenshot(path=os.path.join(SHOTS, "profiles-menu-390.png"), full_page=False)
                    page.keyboard.press("Escape")
                finally:
                    open(path, "w").write(keep)
                page.set_viewport_size({"width": 390, "height": 844})
                page.locator("#tab-logins").click()
                time.sleep(0.3)
                th = page.evaluate("[...document.querySelectorAll('.tabs button')].map(b => [b.textContent, Math.round(b.getBoundingClientRect().height)])")
                assert all(h <= 46 for _, h in th), ("a tab label wraps", th)  # one line each: the bar scrolls instead
                wide = page.evaluate("[...document.querySelectorAll('#view-logins *, header *')].filter(e => e.getBoundingClientRect().right > 391 && !e.closest('.ac-scroll')).slice(0, 6).map(e => e.tagName + '.' + e.className + ' ' + Math.round(e.getBoundingClientRect().right))")
                assert page.evaluate("document.documentElement.scrollWidth") <= 390, ("sideways scroll in Compare logins", wide)
                expect(page.locator("#ac-mcp .ac-scroll.ac-more")).to_have_count(1)  # the fade says more is to the side
                pos = page.evaluate("getComputedStyle(document.querySelector('#ac-mcp tbody th.ac-name')).position")
                assert pos == "sticky", pos
                page.locator("#ac-only button", has_text="All").click()
                n = page.locator("#ac-mcp button.ac-ic").count()
                assert n and min(box(page, "#ac-mcp button.ac-ic", i)["h"] for i in range(n)) >= 44
                page.locator("tr[data-row=wiki] .ac-btn").click()
                page.locator("#ac-menu .ac-mi", has_text="Remove from this login").click()
                bar = box(page, "#ac-bar")
                print("      390 px folded bar height:", bar["h"])
                assert bar["h"] <= 844 * 0.2, bar
                expect(page.locator("#ac-list")).to_have_text("Show")
                page.screenshot(path=os.path.join(SHOTS, "accounts-390.png"), full_page=False)
                page.locator("#ac-list").click()
                page.screenshot(path=os.path.join(SHOTS, "accounts-390-open.png"), full_page=False)
                page.locator("#ac-revert").click()
            check("390 px: no sideways scroll and 44 px targets", phone)

            # ---- faults found by the journeys of run bd0101: each check fails on the code before its fix
            def edit_fixture(name, fn):
                path = os.path.join(FIX, name)
                orig = open(path).read()
                data = json.loads(orig)
                fn(data)
                json.dump(data, open(path, "w"))
                return lambda: open(path, "w").write(orig)

            def page_at(w, h, hash_):
                pg = ctx.new_page()
                pg.set_viewport_size({"width": w, "height": h})
                pg.goto(URL + "/" + hash_)
                return pg

            def stop_keeps_keyboard_and_sends_once():
                pg = page_at(1440, 900, "#sessions")
                pg.wait_for_selector("[data-stop]")
                # the stop answers 1 s late, in the page itself: a sleep in a Python route handler can run before the next
                # press is sent, so that press would land after the stop instead of while it runs
                pg.evaluate("""() => { const f0 = window.fetch; window.__stops = 0;
                  window.fetch = (u, o) => String(u).includes('/api/stop') ? (window.__stops++, new Promise((r) => setTimeout(r, 1000)).then(() =>
                    new Response('{}', { status: 200, headers: { 'Content-Type': 'application/json' } }))) : f0(u, o); }""")
                pg.focus('[data-stop="3c5d7e22"]')
                pg.keyboard.press("Enter")
                assert pg.evaluate("document.activeElement.dataset.stop") == "3c5d7e22", "focus left the Stop button"
                pg.keyboard.press("Enter")  # Confirm, from the keyboard
                pg.evaluate("document.querySelector('[data-stop=\"3c5d7e22\"]').click()")  # a press while it runs
                pg.wait_for_timeout(200)
                assert pg.locator('[data-stop="3c5d7e22"]').inner_text() != "Confirm", "still says Confirm while the stop runs"
                pg.wait_for_timeout(1500)
                assert pg.evaluate("window.__stops") == 1, pg.evaluate("window.__stops")
                pg.close()
            check("Stop keeps the keyboard on its button, shows that it runs, and sends one stop", stop_keeps_keyboard_and_sends_once)

            def refused_stop_reads_the_list_again():
                pg = page_at(1440, 900, "#sessions")
                pg.wait_for_selector("[data-stop]")
                reads = []
                pg.on("request", lambda r: reads.append(1) if r.url.endswith("/api/sessions") else None)
                pg.route("**/api/stop", lambda r: r.fulfill(status=400, body='{"error":"sessions: no running session"}', content_type="application/json"))
                pg.click('[data-stop="4d6e6f33"]')
                pg.click('[data-stop="4d6e6f33"]')
                pg.wait_for_timeout(500)
                assert reads, "the list was not read again after a refused stop"
                expect(pg.locator("#s-msg")).to_contain_text("no running session")
                pg.focus('[data-stop="4d6e6f33"]')
                pg.evaluate("window.dispatchEvent(new Event('focus'))")  # a read while a button has the keyboard
                pg.wait_for_timeout(300)
                assert pg.evaluate("document.activeElement.dataset.stop") == "4d6e6f33", "a repaint took the keyboard"
                pg.close()
            check("a stop the server refuses reads the list again and keeps the reason", refused_stop_reads_the_list_again)

            def long_lists():
                def more(d):
                    for i in range(24):
                        d["rows"].append({"id": "%08x" % (0xa0000000 + i), "sessionId": "s-%d" % i, "name": ("a-very-long-session-name-for-the-quarterly-reconciliation-of-northbank-ledger-%02d" % i) if i % 3 == 0 else "ledger-%02d" % i,
                                          "kind": "bg", "state": ["working", "blocked", "done", "idle", "waiting", "failed"][i % 6], "where": "bg", "cwd": "/home/me/northbank/ledger-%d" % i})
                undo = edit_fixture("sessions.json", more)
                try:
                    pg = page_at(390, 844, "#sessions")
                    pg.wait_for_selector(".s-row")
                    # the names that share a beginning can be told apart: the whole name is drawn
                    tail = pg.evaluate("[...document.querySelectorAll('.s-name')].filter(n => n.textContent.endsWith('ledger-03'))[0].scrollWidth <= [...document.querySelectorAll('.s-name')].filter(n => n.textContent.endsWith('ledger-03'))[0].clientWidth")
                    assert tail, "a long name is cut"
                    # the state filter is one row
                    ys = pg.evaluate("[...document.querySelectorAll('#s-filter button')].map(b => Math.round(b.getBoundingClientRect().y))")
                    assert len(set(ys)) == 1, ys
                    # an answer to Open is on screen however far the list is scrolled
                    pg.route("**/api/open", lambda r: r.fulfill(status=400, body='{"error":"sessions: an interactive session open in another terminal"}', content_type="application/json"))
                    pg.locator("[data-open]").last.scroll_into_view_if_needed()
                    pg.locator("[data-open]").last.click()
                    pg.wait_for_timeout(300)
                    top = pg.evaluate("document.getElementById('s-msg').getBoundingClientRect().top")
                    assert 0 <= top < 844, top
                    pg.close()
                finally:
                    undo()
            check("long lists: whole names, a one-row State filter, and an Open answer that stays on screen", long_lists)

            def kit_controls_are_drawn():
                pg = page_at(1440, 900, "#skills")
                pg.wait_for_selector("#sk-tree .sk-row")
                pg.locator("#sk-mine button", has_text="All sources").click()
                on, off = [pg.evaluate("s => getComputedStyle(document.querySelector(s)).backgroundColor", f"#sk-mine button[aria-pressed={v}]") for v in ("true", "false")]
                assert on != off, (on, off)
                pg.locator("#sk-acct .dd-btn").first.click()
                assert pg.evaluate("getComputedStyle(document.querySelector('#sk-acct .dd-menu')).position") == "fixed"
                pg.keyboard.press("Escape")
                pg.locator("#sk-open").click()
                sizes = pg.evaluate("[...document.querySelectorAll('.tgl')].map(t => { const r = t.getBoundingClientRect(); const k = t.firstChild.getBoundingClientRect(); return [r.width, r.height, k.width, k.height]; })")
                assert sizes and all(w >= 24 and h >= 24 and kw > 0 and kh > 0 for w, h, kw, kh in sizes), sizes[:3]
                colours = pg.evaluate("[...new Set([...document.querySelectorAll('.tgl-track')].map(t => getComputedStyle(t).backgroundColor))]")
                assert colours and "0, 0, 0, 0" not in colours[0], colours  # a drawn track, on or off
                pg.close()
            check("Skills: the menus float, the switches are drawn and 24 px, the pressed segment shows", kit_controls_are_drawn)

            def grid_faults():
                def more(d):
                    d["profiles"].append(dict(d["profiles"][1], name="work"))
                    for i in range(11):
                        d["folders"].append({"path": "/home/me/projects/app-%02d" % i, "display": "x", "sessions": 1, "lastUsed": 1.0, "source": {"kind": "here", "profile": "personal", "from": None, "content": None}})
                    d["folders"].append({"path": "/home/me/projects/hand", "display": "x", "sessions": 2, "lastUsed": 1.0, "source": {"kind": "custom", "profile": None, "from": None, "content": "profile personal\n"}})
                    d["folders"].append({"path": "/home/me/projects/clients/northbank/very-long-service-name-for-the-ledger-reconciliation-batch-worker-2", "display": "x", "sessions": 1, "lastUsed": 1.0, "source": {"kind": "here", "profile": "personal", "from": None, "content": None}})
                    for i in range(40):
                        d["tools"].append({"id": "tool%02d@market" % i, "kind": "plugin", "label": "tool-%02d" % i, "locked": False, "loginOff": i % 2 == 0})
                undo = edit_fixture("profiles.json", more)
                try:
                    pg = page_at(1440, 900, "#profiles")
                    pg.wait_for_selector(".g-table")
                    # a folder under no profile is listed, never dropped
                    assert "hand" in pg.inner_text(".g-fixed"), "a hand-written folder is not shown"
                    # a plugin the login has on goes to off, never to added
                    chat = pg.locator('.g-dot[aria-label^="notes in personal"]')
                    chat.click()
                    assert pg.locator('.g-dot[aria-label^="notes in personal"]').get_attribute("aria-label").endswith("off"), "notes went to added"
                    pg.locator(".g-save button", has_text="Undo").click()
                    # the keyboard reaches the folder menu and its arrow keys move in it
                    pg.focus("button.g-chip >> nth=0")
                    pg.keyboard.press("Enter")
                    assert pg.evaluate("document.activeElement.closest('.g-menu') !== null"), "focus stayed on the chip"
                    assert pg.evaluate("document.activeElement.disabled") is False
                    pg.keyboard.press("ArrowDown")
                    assert pg.evaluate("document.activeElement.closest('.g-menu') !== null")
                    pg.keyboard.press("Escape")
                    assert pg.evaluate("document.activeElement.classList.contains('g-chip')"), "focus did not go back to the chip"
                    # the profile header and the tool names stay in view in a long grid
                    pg.evaluate("document.querySelector('.g-card').scrollTo(400, 600)")
                    hdr = pg.evaluate("document.querySelector('.g-ph').getBoundingClientRect().top")
                    tool = pg.evaluate("document.querySelector('.g-tool').getBoundingClientRect().left")
                    cardtop = pg.evaluate("document.querySelector('.g-card').getBoundingClientRect()")
                    assert abs(hdr - cardtop["top"]) < 3 and 0 <= hdr < 900, (hdr, cardtop)
                    assert tool >= cardtop["left"] - 1, (tool, cardtop)
                    pg.close()
                    # a save whose push failed says so
                    pg = page_at(1440, 900, "#profiles")
                    pg.wait_for_selector(".g-table")
                    pg.route("**/api/profiles/save", lambda r: r.fulfill(status=200, content_type="application/json",
                             body='{"committed":true,"commit":"abc","pushed":false,"pushError":"fatal: no upstream","hasRemote":true}'))
                    pg.locator('.g-dot[aria-label^="notes in personal"]').click()
                    pg.locator(".g-save .primary").click()
                    expect(pg.locator("#p-msg")).to_contain_text("push failed")
                    expect(pg.locator("#p-msg")).to_have_class(re.compile("bad"))
                    pg.close()
                    # a phone: a long folder name does not turn its column into a strip
                    pg = page_at(390, 844, "#profiles")
                    pg.wait_for_selector(".g-table")
                    widths = pg.evaluate("[...document.querySelectorAll('.g-ph')].map(h => Math.round(h.getBoundingClientRect().width))")
                    assert min(widths) >= 90, widths
                    pill = pg.evaluate("document.querySelector('.g-pill').getBoundingClientRect().height")
                    assert pill < 30, pill
                    pg.close()
                finally:
                    undo()
            check("Profiles: a hand-written folder shows, a plugin from the login goes to off, the menu takes the keyboard, the header stays, a failed push is said, a phone keeps its columns", grid_faults)

            def logins_faults():
                def big(d):
                    d["rows"] = [{"group": "mcp", "id": "server-number-%03d-with-a-long-name" % i, "label": "server-number-%03d-with-a-long-name" % i, "sub": "", "differs": True,
                                  "cells": {a["name"]: ("on" if (i + j) % 3 else "off") for j, a in enumerate(d["accounts"])}} for i in range(129)]
                undo = edit_fixture("accounts.json", big)
                try:
                    pg = page_at(1440, 900, "#logins")
                    pg.wait_for_selector(".ac-table")
                    pg.locator("#ac-only button", has_text="All").click()
                    pg.evaluate("document.querySelector('.ac-scroll').scrollTo(0, 2000)")
                    top = pg.evaluate("document.querySelector('.ac-table thead th:nth-child(2)').getBoundingClientRect().top")
                    assert 0 <= top < 900, ("the login names left the screen", top)
                    pg.close()
                    pg = page_at(390, 844, "#logins")
                    pg.wait_for_selector(".ac-table")
                    pg.locator("#ac-only button", has_text="All").click()
                    t = pg.evaluate("(() => { const d = document.querySelector('.ac-t'); return [d.scrollWidth > d.clientWidth, getComputedStyle(d).textOverflow, document.querySelector('th.ac-name[scope=row]').title]; })()")
                    assert t[1] == "ellipsis" and "server-number" in t[2], t
                    ys = pg.evaluate("[...document.querySelectorAll('#ac-only button')].map(b => Math.round(b.getBoundingClientRect().y))")
                    assert len(set(ys)) == 1, ys
                    pg.close()
                finally:
                    undo()
            check("Compare logins: the login names stay in view, a long name has an ellipsis and a title, the filters are one row", logins_faults)

            def fresh(storage=None):
                pg = ctx.new_page()
                pg.on("pageerror", lambda e: errors.append(str(e)))
                if storage:
                    pg.add_init_script("for (const [k, v] of Object.entries(%s)) localStorage.setItem(k, v);" % json.dumps(storage))
                pg.goto(URL + "/#sessions")
                expect(pg.locator("#s-rows .s-row").first).to_be_visible()
                return pg

            def skills_with(pg, change):
                # /api/skills as the fixture gives it, changed by `change` (a machine -> None function)
                def h(r):
                    resp = r.fetch()
                    d = resp.json()
                    for m in d["machines"]:
                        change(m)
                    r.fulfill(response=resp, body=json.dumps(d))
                pg.route("**/api/skills", h)

            def open_says_what_happened():
                pg = fresh()
                line = "cd /tmp && /home/me/.local/bin/claude attach 3c5d7e22"
                pg.route("**/api/open", lambda r: r.fulfill(status=200, content_type="application/json", body=json.dumps(
                    {"id": "3c5d7e22", "label": "today-abc-195", "command": line, "action": "printed"})))
                pg.locator('[data-open="3c5d7e22"]').click()
                expect(pg.locator("#s-msg")).to_contain_text(line)
                pg.close()
            check("Open on a computer without Ghostty shows the attach line the server printed", open_says_what_happened)

            def open_is_busy():
                pg = fresh()
                pg.evaluate("""() => { let n = 0; const f = window.fetch; window.fetch = async (u, o) => {
                  if (String(u).includes('/api/open')) { n++; if (n === 1) return new Response('x', {status: 502});
                    await new Promise((r) => setTimeout(r, 1500)); }
                  return f(u, o); }; }""")
                btn = pg.locator('[data-open="3c5d7e22"]')
                btn.click()
                expect(pg.locator("#s-msg")).to_have_class(re.compile(r"\bbad\b"))
                before = len([w for w in writes() if "open" in w])
                btn.click()
                expect(btn).to_be_disabled()
                expect(btn).to_have_attribute("aria-busy", "true")
                expect(pg.locator("#s-msg")).not_to_have_class(re.compile(r"\bbad\b"))
                btn.click(force=True)
                expect(btn).to_be_enabled(timeout=5000)
                btn.focus()
                pg.keyboard.press("Enter")  # pressed from the keyboard: the focus comes back to the button when it is done
                expect(btn).to_be_disabled()
                expect(btn).to_be_enabled(timeout=5000)
                expect(btn).to_be_focused()
                assert len([w for w in writes() if "open" in w]) == before + 2, writes()
                pg.close()
            check("Open shows it is busy, clears the last error and sends one open however often it is pressed", open_is_busy)

            def option_words_fit():
                pg = fresh()
                def add(m):
                    for src in m["c"]:
                        if src["t"] == "notes":
                            src["settings"] = [{"key": "style", "type": "string", "title": "Style", "description": "Writing style", "sensitive": False,
                                                "required": False, "multiple": False, "options": ["short", "long"], "default": "short"}]
                skills_with(pg, add)
                pg.goto(URL + "/#skills")
                pg.locator("#sk-mine button", has_text="All sources").click()
                pg.locator("#sk-tree .sk-row.k-source", has_text="notes").first.locator(".sk-t").click()
                bs = pg.locator("#sk-pane .sk-optseg button")
                expect(bs).to_have_count(2)
                expect(bs.nth(0)).to_have_attribute("title", "short · default")
                expect(bs.nth(1)).to_have_attribute("title", "long")
                pg.close()
            check("every option of a plugin setting carries its whole words, the default's mark included", option_words_fit)

            def staged_file_reopens():
                pg = fresh()
                md = "---\nname: house-style\ndescription: Rules for pages.\n---\n# House style\n"
                def h(r):
                    body = json.loads(r.request.post_data or "{}")
                    if body.get("op") == "file":
                        return r.fulfill(status=200, content_type="application/json", body=json.dumps(
                            {"path": body.get("path"), "text": md, "base": "b0", "ro": False, "repo": "", "branch": "", "dirty": False, "others": 0}))
                    r.continue_()
                pg.route("**/api/skills/op", h)
                pg.goto(URL + "/#skills")
                pg.locator("#sk-tree .sk-row", has_text="house-style").first.locator(".sk-t").click()
                row = pg.locator("#sk-tree .sk-row", has_text="house-style").first
                if row.get_attribute("aria-expanded") == "false":
                    row.locator(".sk-chev").click()
                pg.locator("#sk-tree .sk-row.k-file", has_text="SKILL.md").first.locator(".sk-t").click()
                pg.locator("#sk-pane button", has_text="Edit file").click()
                pg.locator("#sk-pane textarea").fill(md.replace("Rules for pages.", "EDIT-A."))
                pg.locator("#sk-pane button", has_text="Stage change").click()
                pg.locator("#sk-pane button", has_text="Edit file").click()
                ta = pg.locator("#sk-pane textarea")
                expect(ta).to_have_value(re.compile("EDIT-A"))
                ta.fill(ta.input_value() + "EDIT-B\n")
                pg.locator("#sk-pane button", has_text="Stage change").click()
                pg.wait_for_timeout(1000)  # a route answers only while Playwright waits, never in time.sleep
                ops = [w["skills_op"] for w in writes() if "skills_op" in w and w["skills_op"].get("op") == "preview"]
                text = [c for c in ops[-1]["changes"] if c["kind"] == "file"][0]["text"]
                assert "EDIT-A" in text and "EDIT-B" in text, text
                pg.locator("#sk-pane button", has_text="Edit file").click()
                pg.locator("#sk-pane textarea").fill(md)  # back to the text on disk: nothing is left to stage
                pg.locator("#sk-pane button", has_text="Stage change").click()
                expect(pg.locator("#sk-pend")).to_be_hidden()
                pg.close()
            check("a staged file edit opens again in Edit file, and a second edit keeps the first", staged_file_reopens)

            def launch_read_tags():
                pg = fresh({"sessions-skills-launch": "job"})
                pg.goto(URL + "/#skills")
                pg.locator("#sk-mine button", has_text="All sources").click()
                pg.locator("button", has_text="Open skills").click()
                for name in ("notes", "house-style"):
                    r = pg.locator("#sk-tree .sk-row.k-skill", has_text=name).first
                    expect(r.locator(".sk-read .sk-tag.sk-off")).to_have_count(1)
                    expect(r.locator(".sk-read .dd")).to_have_count(0)
                    expect(r.locator(".sk-tok")).to_have_text("")
                expect(pg.locator("#sk-tree .sk-row.k-source", has_text="notes").first.locator(".sk-read .sk-tag.sk-off")).to_have_count(1)
                r = pg.locator("#sk-tree .sk-row.k-skill", has_text="my-own").first
                expect(r.locator(".sk-read .sk-tag.sk-off")).to_have_count(0)
                pg.locator("#sk-tree .sk-row.k-skill", has_text="house-style").first.locator(".sk-t").click()
                expect(pg.locator("#sk-pane .sk-li", has_text="When read").locator(".sk-tag.sk-off")).to_have_count(1)
                expect(pg.locator("#sk-pane .sk-li", has_text="When read").locator(".dd")).to_have_count(0)
                pg.evaluate("localStorage.setItem('sessions-skills-launch', 'default')")
                pg.close()
            check("under a launch profile that leaves a plugin out, its skills say they are not read and cost nothing", launch_read_tags)

            def staged_hide_marks_the_cell():
                pg = fresh()
                pg.goto(URL + "/#logins")
                pg.locator("tr[data-row=wiki] .ac-btn").click()
                pg.locator("#ac-menu .ac-mi", has_text="Hide in profile job").click()
                work = pg.locator("tr[data-row=wiki] td").nth(2)  # @work: job names no login, so it reaches every login
                expect(work.locator(".ac-staged")).to_have_count(1)
                work.locator(".ac-staged").click()
                expect(pg.locator("tr[data-row=wiki] .ac-staged")).to_have_count(0)
                expect(pg.locator("#ac-bar")).to_have_count(0)
                pg.locator("tr[data-row=wiki] .ac-btn").click()
                pg.locator("#ac-menu .ac-mi", has_text="Hide in profile personal").click()
                pg.locator("tr[data-row=wiki] .ac-btn").click()
                expect(pg.locator("#ac-menu .ac-mi", has_text="Hide in profile personal")).to_have_attribute("aria-checked", "true")
                pg.locator("#ac-menu .ac-mi", has_text="Hide in profile personal").click()
                expect(pg.locator("#ac-bar")).to_have_count(0)
                pg.close()
                pg = fresh()
                def saved(r):
                    resp = r.fetch()
                    d = resp.json()
                    for p in d["profiles"]:
                        if p["name"] == "job":
                            p["hidden"] = p["hidden"] + ["wiki", "tracker"]
                    r.fulfill(response=resp, body=json.dumps(d))
                pg.route("**/api/accounts*", saved)
                pg.goto(URL + "/#logins")
                expect(pg.locator("tr[data-row=wiki] td").nth(2).locator(".ac-btn")).to_have_attribute("aria-label", re.compile("^hidden in profile job"))
                # @main's cells answer for personal, which prefers it and does not hide tracker: job does not hide them
                pg.locator("#ac-only button", has_text="All").click()
                expect(pg.locator("tr[data-row=tracker] td").nth(0).locator(".ac-btn")).to_have_attribute("aria-label", re.compile("^needs sign-in"))
                pg.close()
            check("a hide staged for a profile marks the cell, takes back when pressed, and shows hidden after Save", staged_hide_marks_the_cell)

            def quiet():
                assert not errors, errors
                assert hosts == {"127.0.0.1:%d" % PORT}, hosts
            check("no console error and no request to another host", quiet)
            edge_cases(b)
            b.close()
    finally:
        proc.terminate()
        proc.wait(timeout=5)
    failed = [r for r in results if not r[1]]
    print("\n%d checks, %d failed. Screenshots and fixtures: %s" % (len(results), len(failed), OUT))
    return len(failed)


if __name__ == "__main__":
    import urllib.error  # noqa: E402
    sys.exit(main())
