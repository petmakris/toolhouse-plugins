"""sessions open (a Ghostty tab around `claude attach <exact id>`), sessions stop, sessions sessions and the CLI's verbs, with
a fake `claude`, a fake osascript and a fake ps."""
import json
import os
import re
import stat
import subprocess
import sys

import pytest

from sessions_testkit import ROOT, sessions, world  # noqa: F401

import sessions_tab  # noqa: E402

FAKE_OSA = """#!%s
import json, os, sys
script = sys.stdin.read()
d = os.environ["OSA_DIR"]
kind = "open" if "new surface configuration" in script else "focus" if "select tab" in script else "list"
with open(os.path.join(d, "osa.jsonl"), "a") as f:
    f.write(json.dumps({"kind": kind, "args": sys.argv[2:]}) + "\\n")
if kind == "list":
    sys.stdout.write(open(os.path.join(d, "terminals.txt")).read() if os.path.exists(os.path.join(d, "terminals.txt")) else "")
elif kind == "open":
    print("/dev/ttys099")
else:
    print("focused")
"""

FAKE_PS = """#!%s
import os, sys
a = sys.argv[1:]
d = os.environ["OSA_DIR"]
key = "tty-" + a[a.index("-t") + 1] if "-t" in a else "pid-" + a[a.index("-p") + 1] if "-p" in a else "none"
p = os.path.join(d, key)
sys.stdout.write(open(p).read() if os.path.exists(p) else "")
"""


@pytest.fixture
def mac(world):
    """A fake Ghostty: osascript and ps are scripts; terminals.txt is what the list script answers."""
    d = os.path.join(world.base, "osa")
    os.makedirs(d)
    for name, body in (("osascript", FAKE_OSA), ("ps", FAKE_PS)):
        path = os.path.join(d, name)
        open(path, "w").write(body % sys.executable)
        os.chmod(path, os.stat(path).st_mode | stat.S_IXUSR)
    world.mp.setenv("OSA_DIR", d)
    world.mp.setenv("SESSIONS_OSASCRIPT", os.path.join(d, "osascript"))
    world.mp.setenv("SESSIONS_PS", os.path.join(d, "ps"))

    class M:
        dir = d

        def calls(self):
            try:
                return [json.loads(x) for x in open(os.path.join(d, "osa.jsonl"))]
            except OSError:
                return []

        def put(self, name, text):
            open(os.path.join(d, name), "w").write(text)
    return M()


SID = "bbbb0002-0000-4000-8000-000000000000"


def a_session(world):
    """One background session, `bbbb0002`, in the default account's list. -> its folder."""
    folder = world.folder("b")
    world.agents({"id": "bbbb0002", "sessionId": SID, "name": "nightly", "pid": 4242, "kind": "background",
                  "state": "done", "cwd": folder})
    return folder


def test_open_starts_a_tab_with_the_absolute_claude_path_the_exact_id_and_folder(world, mac):
    folder = a_session(world)
    world.mp.setenv("SESSIONS_CLAUDE_BIN", os.path.join(world.stub_dir, "claude"))
    code, out, err = world.run("open", "bbbb0002")
    assert (code, out, err) == (0, "opened nightly\n", "")
    kinds = [c["kind"] for c in mac.calls()]
    assert kinds == ["list", "open"]
    cmd, cwd, env, name = mac.calls()[1]["args"]
    assert cmd == "%s attach bbbb0002" % os.path.join(world.stub_dir, "claude")
    assert os.path.isabs(cmd.split()[0]) and re.search(r" attach [0-9a-f]{8}$", cmd)
    assert (cwd, env, name) == (folder, "", "nightly")


def test_open_finds_claude_by_its_absolute_path_when_it_is_only_on_path(world, mac, monkeypatch):
    a_session(world)
    monkeypatch.setenv("SESSIONS_CLAUDE_BIN", "claude")
    monkeypatch.setenv("PATH", world.stub_dir + os.pathsep + os.environ["PATH"])
    assert sessions_tab.claude_path() == os.path.join(world.stub_dir, "claude")


def test_open_focuses_the_tab_that_already_attaches_and_opens_no_second_one(world, mac):
    a_session(world)
    mac.put("terminals.txt", "1\t1\t/dev/ttys003\n1\t2\t/dev/ttys007\n")
    mac.put("tty-ttys007", "-/Users/x/.local/bin/claude attach bbbb0002\n")
    mac.put("tty-ttys003", "zsh\n")
    code, out, _ = world.run("open", "bbbb0002")
    assert (code, out) == (0, "focused nightly\n")
    assert [(c["kind"], c["args"]) for c in mac.calls()] == [("list", []), ("focus", ["1", "2"])]


def test_the_list_script_binds_the_tab_character_outside_the_ghostty_tell_block():
    # Inside `tell application "Ghostty"` the word `tab` is Ghostty's tab class, so `& tab &` wrote the word "tab"
    # and the dedupe never found the tab that already attaches.
    script = sessions_tab.LIST_SCRIPT
    inside = script[script.index('tell application "Ghostty"'):script.index("end tell")]
    assert not re.search(r"&\s*tab\s*&", inside)
    assert "set sep to character id 9" in script[:script.index('tell application "Ghostty"')]


def test_open_never_matches_another_sessions_attach_by_a_prefix(world, mac):
    a_session(world)
    mac.put("terminals.txt", "1\t1\t/dev/ttys003\n")
    mac.put("tty-ttys003", "claude attach bbbb00021\nclaude attach nightly\n")
    code, out, _ = world.run("open", "bbbb0002")
    assert out == "opened nightly\n" and [c["kind"] for c in mac.calls()] == ["list", "open"]


def test_open_refuses_an_interactive_session_in_another_terminal_and_focuses_one_in_ghostty(world, mac):
    world.agents({"id": "dddd0004", "sessionId": "dddd0004-0000-4000-8000-000000000000", "name": "chat", "pid": 555,
                  "kind": "interactive", "status": "idle", "cwd": "/w"})
    code, _, err = world.run("open", "dddd0004")
    assert code == 1 and err == "sessions: chat is an interactive session open in another terminal (pid 555).\n"
    assert mac.calls() == []  # no tty, so no Ghostty tab can hold it
    mac.put("pid-555", "ttys004\n")
    mac.put("terminals.txt", "2\t3\t/dev/ttys004\n")
    code, out, _ = world.run("open", "dddd0004")
    assert (code, out) == (0, "focused chat\n") and mac.calls()[-1] == {"kind": "focus", "args": ["2", "3"]}


def test_open_print_and_a_computer_without_ghostty_print_the_attach_line(world, mac):
    folder = a_session(world)
    code, out, _ = world.run("open", "bbbb0002", "--print")
    assert code == 0 and out.strip().endswith("attach bbbb0002") and "CLAUDE_CONFIG_DIR" not in out
    assert out.startswith("cd %s && " % folder) and mac.calls() == []
    world.mp.delenv("SESSIONS_OSASCRIPT")
    world.mp.setenv("SESSIONS_PLATFORM", "linux")
    code, out2, _ = world.run("open", "bbbb0002")
    assert (code, out2) == (0, out) and mac.calls() == []


def test_open_takes_only_an_exact_id_and_never_guesses_without_a_list(world, mac):
    a_session(world)
    code, _, err = world.run("open", "cccc0003")
    assert code == 1 and "no running session cccc0003" in err
    world.mp.setenv("STUB_AGENTS_BROKEN", "1")
    code, _, err = world.run("open", "bbbb0002")
    assert code == 1 and "cannot read the session list" in err
    for target in ("nightly", "today/346", "bbbb"):
        code, _, err = world.run("open", target)
        assert code == 2 and "8-hex id" in err, target  # a name is never a target: it would reach `attach` as a prefix
    assert [c for c in mac.calls() if c["kind"] == "open"] == []


def test_stop_stops_a_background_session_and_refuses_an_interactive_one(world):
    a_session(world)
    code, out, _ = world.run("stop", "bbbb0002")
    assert (code, out) == (0, "stopped nightly (bbbb0002)\n")
    [call] = [c for c in world.calls() if c["argv"][0] == "stop"]
    assert call["argv"] == ["stop", "bbbb0002"] and call["config_dir"] is None
    world.agents({"id": "dddd0004", "sessionId": "dddd0004-x", "name": "chat", "pid": 5, "kind": "interactive"})
    code, _, err = world.run("stop", "dddd0004")
    assert code == 1 and "interactive" in err
    assert len([c for c in world.calls() if c["argv"][0] == "stop"]) == 1


def test_a_target_is_the_id_a_row_shows_not_the_start_of_another_rows_session_id(world):
    world.agents({"id": "ffff0000", "sessionId": "abcd1234-0000-4000-8000-00000000000a", "name": "first bg", "pid": 11,
                  "kind": "background"},
                 {"id": "abcd1234", "sessionId": "abcd1234-1111-4000-8000-00000000000b", "name": "second bg", "pid": 12,
                  "kind": "background"})
    code, out, _ = world.run("stop", "abcd1234")
    assert (code, out) == (0, "stopped second bg (abcd1234)\n")
    assert [c["argv"] for c in world.calls() if c["argv"][0] == "stop"] == [["stop", "abcd1234"]]


def test_two_rows_that_show_the_same_id_are_refused_not_picked_between(world):
    world.agents({"sessionId": "abcd1234-0000-4000-8000-00000000000a", "name": "one", "pid": 11, "kind": "background"},
                 {"sessionId": "abcd1234-1111-4000-8000-00000000000b", "name": "two", "pid": 12, "kind": "background"})
    code, _, err = world.run("stop", "abcd1234")
    assert code == 1 and "more than one" in err
    assert [c for c in world.calls() if c["argv"][0] == "stop"] == []


def test_sessions_lists_the_live_rows(world):
    world.agents({"id": "bbbb0002", "sessionId": SID, "name": "nightly", "pid": 1,
                  "kind": "background", "state": "working", "cwd": "/b", "startedAt": 2},
                 {"id": "dddd0004", "sessionId": "dddd0004-x", "name": "chat", "pid": 5, "kind": "interactive",
                  "status": "idle", "cwd": "/w", "startedAt": 1})
    code, out, _ = world.run("sessions", "--json")
    rows = json.loads(out)
    keys = {"id", "sessionId", "name", "kind", "state", "where", "cwd"}
    assert code == 0 and all(keys <= set(r) for r in rows) and not any("cluster" in r for r in rows)
    assert [(r["id"], r["kind"], r["state"], r["where"]) for r in rows] == [
        ("bbbb0002", "bg", "working", "bg"), ("dddd0004", "cli", "idle", "terminal")]
    code, out, _ = world.run("sessions")
    assert code == 0 and "nightly" in out and "chat" in out
    world.mp.setenv("STUB_AGENTS_BROKEN", "1")
    code, _, err = world.run("sessions")
    assert code == 1 and "cannot read the session list" in err


def test_tail_prints_the_last_turns_of_a_sessions_transcript(world):
    from sessions_testkit import prompt, said, write_transcript
    a_session(world)
    write_transcript(os.path.join(world.home, ".claude", "projects", "p", SID + ".jsonl"),
                     [prompt("first", 1000), said("one", 1001), prompt("second", 1002), said("two", 1003)])
    code, out, _ = world.run("tail", "bbbb0002", "--turns", "1", "--json")
    turns = json.loads(out)["turns"]
    assert code == 0 and [(t["role"], t["text"]) for t in turns] == [("user", "second"), ("assistant", "two")]
    code, out, _ = world.run("tail", "bbbb0002")
    assert code == 0 and "claude" in out and "two" in out


# ---------------------------------------------------------------- the CLI and the cut

RETIRED = ["tell", "ask", "answer", "ack", "wait", "thread", "notify", "inbox", "todo", "todos", "tools", "skills",
           "profiles", "history", "canary", "attach", "session", "join", "leave", "ls", "forget",
           "statusline", "spawn", "respawn", "hub", "_control", "_members", "_rename-here", "_open-window",
           "_force-stop", "import", "rebuild", "describe", "reclassify", "take", "pick", "cluster"]


@pytest.mark.parametrize("verb", RETIRED)
def test_no_retired_verb_parses(world, verb):
    code, out, err = world.run(verb)
    assert code == 2 and "invalid choice" in err


def test_help_lists_only_the_verbs_of_this_computer():
    r = subprocess.run([sys.executable, os.path.join(ROOT, "sessions.py"), "--help"], capture_output=True, text=True)
    assert r.returncode == 0
    assert re.search(r"\{sessions,open,stop,name,tail,ui,profile,doctor,install\}", r.stdout)
    for word in ("machine", "hub", "session index", "respawn", "take", "cluster"):
        assert word not in r.stdout.lower(), word


PAGE_FILES = ("ui", "sessions_page.py", os.path.join("tests", "test_sessions_ui.py"),
              os.path.join("tests", "test_sessions_hardening.py"), os.path.join("tools", "sessions_ui_e2e.py"))


def test_nothing_in_sessions_knows_another_computer_or_the_cut_parts():
    """`grep -rn "ssh\\|machines.json\\|sessions_dir\\|respawn\\|PETROS" sessions/` finds nothing outside the page
    job's files (and this test, which names them). Profiles and Skills came back on 12 December 2026 for this computer
    only: their remote verbs (`_skills`, `_skills_op`), fan-out and the question route stay out."""
    pat = re.compile(r"\bssh\b|machines\.json|sessions_dir|respawn|PETROS|\b_skills(_op)?\b|fan_out|run_remote|/api/skills/ask"
                     r"|sessions_cluster|sessions_watch|sessions_hook|\bclusters?\b|api/clusters")
    hits = []
    for d, _, files in os.walk(ROOT):
        rel = os.path.relpath(d, ROOT)
        if rel.split(os.sep)[0] in PAGE_FILES or "__pycache__" in rel or rel.split(os.sep)[0] in (".git", ".scratch", ".pytest_cache"):
            continue
        for f in files:
            path = os.path.join(rel, f)
            if path in PAGE_FILES or path == os.path.join("tests", "test_sessions_control.py"):
                continue
            try:
                text = open(os.path.join(d, f), encoding="utf-8").read()
            except (UnicodeDecodeError, OSError):
                continue
            hits += ["%s: %s" % (path, m.group(0)) for m in pat.finditer(text)]
    assert hits == []


def test_no_module_reads_claudes_jobs_daemon_or_sessions_folders():
    pat = re.compile(r"""join\([^)]*["'](jobs|daemon|sessions)["']|/(jobs|daemon|sessions)/""")
    for name in os.listdir(ROOT):
        if name.endswith(".py") and name != "sessions_page.py":  # the page's /api/sessions is a route, not a folder
            assert not pat.search(open(os.path.join(ROOT, name)).read()), name


def test_every_account_folder_is_asked_and_a_shared_session_is_listed_once(tmp_path):
    import sessions_live
    home = str(tmp_path)
    for d, f in ((".claude", "settings.json"), (".claude-b", "settings.json"), (".claude-c", ".claude.json"),
                 (".claude-tool", "notes.txt")):
        os.makedirs(os.path.join(home, d), exist_ok=True)
        open(os.path.join(home, d, f), "w").close()
    assert sessions_live.accounts(home) == [os.path.join(home, n) for n in (".claude", ".claude-b", ".claude-c")]
