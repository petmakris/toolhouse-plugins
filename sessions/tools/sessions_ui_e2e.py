"""End-to-end browser check of the sessions page, in Playwright's headless Chromium, against fixture JSON.

The server is this checkout's sessions_page.py with SESSIONS_PAGE_FIXTURES pointing at a scratch copy of
ui/fixtures (sessions.json, profiles.json, start.json, skills.json and accounts.json, the shape `sessions sessions --json` gives), so nothing touches a real session or ~/.claude. A write is recorded in the folder's writes.json
instead of acting. It drives the Sessions view (the first view), Open and its State filter, the Profiles view (tick two tools for a start line, check a folder, stage a move and revert it, the
switches editor behind a profile's card), the Skills view (sources, account picker,
reading pane, a staged plugin switch, accounts side by side), light also when the system is dark, and 390 px, printing each PASS or FAIL and the computed styles it measured. The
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
results = []


def check(name, fn):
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


def style(page, sel, *props):
    return page.evaluate("([s, ps]) => { const c = getComputedStyle(document.querySelector(s)); return ps.map(p => c[p]); }", [sel, list(props)])


def box(page, sel, i=0):
    return page.evaluate("([s, i]) => { const r = document.querySelectorAll(s)[i].getBoundingClientRect(); return {x: r.x, y: r.y, w: r.width, h: r.height}; }", [sel, i])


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

            def quiet():
                assert not errors, errors
                assert hosts == {"127.0.0.1:%d" % PORT}, hosts
            check("no console error and no request to another host", quiet)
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
