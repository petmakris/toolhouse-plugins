"""ui/logic.js: the decisions of the Logins and Skills views that hold no DOM, run in node."""
import json
import os
import shutil
import subprocess

import pytest

LOGIC = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "ui", "logic.js")
pytestmark = pytest.mark.skipif(not shutil.which("node"), reason="node is not installed")


def run(expr):
    out = subprocess.run(["node", "-e", "const L = require(%s); console.log(JSON.stringify(%s))" % (json.dumps(LOGIC), expr)],
                         capture_output=True, text=True, check=True)
    return json.loads(out.stdout)


def test_a_save_counts_every_hide_show_and_remove_it_did_not_only_the_entries(tmp_path):
    done = [{"kind": "profile", "profile": "personal", "hide": ["tracker"], "show": ["claude.ai Old"]}, {"kind": "remove"}]
    assert run("L.savedCount(%s)" % json.dumps(done)) == 3
    assert run("L.savedCount(%s)" % json.dumps([{"kind": "profile", "hide": ["a"], "show": ["b"]}])) == 2
    assert run("L.savedCount([])") == 0 and run("L.savedCount(undefined)") == 0


def test_a_change_staged_while_save_runs_stays_staged():
    js = ("(() => { const a = {kind:'hide'}, b = {kind:'remove'}, m = new Map([['a', a]]);"
          "const sent = [...m.entries()]; m.set('b', b); m.set('a2', a);"
          "L.dropSent(m, sent); return [...m.keys()]; })()")
    assert run(js) == ["b", "a2"]
    # a key staged again with another object while Save ran is a new choice, not the one sent
    js = "(() => { const m = new Map([['a', {n:1}]]); const sent = [...m.entries()]; m.set('a', {n:2}); L.dropSent(m, sent); return [...m.values()]; })()"
    assert run(js) == [{"n": 2}]


def test_reopening_an_edit_starts_from_the_staged_text_and_keeps_its_base():
    disk = {"text": "disk", "base": "b2"}
    assert run("L.editStart(null, %s)" % json.dumps(disk)) == {"text": "disk", "base": "b2", "moved": False}
    staged = {"text": "mine", "base": "b1"}
    assert run("L.editStart(%s, %s)" % (json.dumps(staged), json.dumps(disk))) == {"text": "mine", "base": "b1", "moved": True}
    assert run("L.editStart(%s, %s)" % (json.dumps({"text": "mine", "base": "b2"}), json.dumps(disk)))["moved"] is False
