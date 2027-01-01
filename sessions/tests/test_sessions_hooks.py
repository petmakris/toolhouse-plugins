"""The plugin's one hook: UserPromptSubmit runs the namer (name.sh)."""
import json
import os

from sessions_testkit import ROOT


def test_hooks_json_runs_only_the_namer_on_each_prompt():
    h = json.load(open(os.path.join(ROOT, "hooks", "hooks.json")))
    assert set(h["hooks"]) == {"UserPromptSubmit"}
    cmd = [x["command"] for g in h["hooks"]["UserPromptSubmit"] for x in g["hooks"]]
    assert cmd == ['sh "${CLAUDE_PLUGIN_ROOT}/hooks/name.sh"']
    assert all(x["timeout"] <= 5 for groups in h["hooks"].values() for g in groups for x in g["hooks"])
    assert sorted(os.listdir(os.path.join(ROOT, "hooks"))) == ["hooks.json", "name.sh"]


def test_the_plugin_names_itself_sessions_and_has_no_marketplace_of_its_own():
    # The release writes the marketplace entry in toolhouse-plugins, without a version.
    assert not os.path.exists(os.path.join(ROOT, ".claude-plugin", "marketplace.json"))
    assert json.load(open(os.path.join(ROOT, ".claude-plugin", "plugin.json")))["name"] == "sessions"
