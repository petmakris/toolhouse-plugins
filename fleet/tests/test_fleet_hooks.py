"""The plugin's hooks: Stop and SessionEnd run the watcher (watch.sh), UserPromptSubmit runs the namer (name.sh);
record.sh is a no-op left for sessions that started before 9 December 2026 and still run the hooks they read at
start."""
import json
import os
import subprocess

from fleet_testkit import ROOT


def test_hooks_json_runs_the_watcher_on_stop_and_session_end_and_the_namer_on_each_prompt():
    h = json.load(open(os.path.join(ROOT, "hooks", "hooks.json")))
    assert set(h["hooks"]) == {"Stop", "SessionEnd", "UserPromptSubmit"}
    cmd = lambda ev: [x["command"] for g in h["hooks"][ev] for x in g["hooks"]]
    assert cmd("Stop") == cmd("SessionEnd") == ['sh "${CLAUDE_PLUGIN_ROOT}/hooks/watch.sh"']
    assert cmd("UserPromptSubmit") == ['sh "${CLAUDE_PLUGIN_ROOT}/hooks/name.sh"']
    assert all(x["timeout"] <= 5 for groups in h["hooks"].values() for g in groups for x in g["hooks"])
    assert sorted(os.listdir(os.path.join(ROOT, "hooks"))) == ["hooks.json", "name.sh", "record.sh", "watch.sh"]


def test_the_retired_recorder_is_a_silent_no_op():
    body = [ln for ln in open(os.path.join(ROOT, "hooks", "record.sh")) if ln.strip() and not ln.startswith("#")]
    assert body == ["exit 0\n"]
    r = subprocess.run(["sh", os.path.join(ROOT, "hooks", "record.sh")], input='{"session_id": "s"}',
                       capture_output=True, text=True, timeout=10)
    assert (r.returncode, r.stdout, r.stderr) == (0, "", "")


def test_the_plugin_names_itself_fleet_and_has_no_marketplace_of_its_own():
    # The release writes the marketplace entry in toolhouse-plugins, without a version.
    assert not os.path.exists(os.path.join(ROOT, ".claude-plugin", "marketplace.json"))
    assert json.load(open(os.path.join(ROOT, ".claude-plugin", "plugin.json")))["name"] == "fleet"
