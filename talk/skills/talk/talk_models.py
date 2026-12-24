"""The Claude models a new note is offered, as the CLI's model aliases or names.

The list is TALK_MODELS (the plugin setting `talk_models`), comma separated; with that unset or empty it is the setting's default
in the plugin's own `.claude-plugin/plugin.json`. The first is the model of a note started with none picked. A note keeps its
model: its front desk and its work runs both start with it.
"""
from __future__ import annotations

import json
import os
import re
from pathlib import Path

MANIFEST = Path(__file__).resolve().parents[2] / ".claude-plugin" / "plugin.json"
NAME = re.compile(r"[A-Za-z0-9][A-Za-z0-9._\[\]-]*")   # never an option of the command line


def declared() -> str:
    try:
        return str(json.loads(MANIFEST.read_text(encoding="utf-8"))["userConfig"]["talk_models"]["default"])
    except (OSError, ValueError, KeyError, TypeError):
        return ""


def offered(environ=None) -> list[str]:
    env = os.environ if environ is None else environ
    names = (n.strip() for n in ((env.get("TALK_MODELS") or "").strip() or declared()).split(","))
    return list(dict.fromkeys(n for n in names if NAME.fullmatch(n)))
