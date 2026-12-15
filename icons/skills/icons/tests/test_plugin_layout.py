"""The repo is one plugin: its manifest names it, and the skill is where Claude Code looks."""
import json
import os

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))


def load(name):
    with open(os.path.join(ROOT, ".claude-plugin", name)) as f:
        return json.load(f)


def test_the_manifest_names_the_plugin_and_the_skill_is_found():
    assert load("plugin.json")["name"] == "icons"
    assert os.path.isfile(os.path.join(ROOT, "skills", "icons", "SKILL.md"))
