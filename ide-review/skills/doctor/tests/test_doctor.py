"""/doctor: its SKILL.md finds doctor.sh from any shell, and doctor.sh says what it could not check."""
from __future__ import annotations

import os
import re
import shutil
import subprocess
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[3]
DOCTOR = ROOT / "skills" / "doctor" / "doctor.sh"


def _block():
    return re.search(r"^```bash\n(.*?)^```", (DOCTOR.parent / "SKILL.md").read_text(), re.S | re.M).group(1)


@pytest.mark.parametrize("shell", ["zsh", "bash", "sh"])
def test_the_skill_finds_the_doctor_in_the_users_shell(tmp_path, shell):
    # zsh splits no unquoted $PATH, and stops at a glob that matches nothing.
    if not shutil.which(shell):
        pytest.skip(f"no {shell} here")
    plugin = tmp_path / "plug in"
    (plugin / "bin").mkdir(parents=True)
    (plugin / "skills" / "doctor").mkdir(parents=True)
    (plugin / "skills" / "doctor" / "doctor.sh").write_text("echo found the doctor; exit 3\n")
    env = {"HOME": str(tmp_path), "PATH": f"/nonexistent/x:{plugin}/bin:/usr/bin:/bin"}
    r = subprocess.run([shutil.which(shell), "-c", _block()], env=env, capture_output=True, text=True, timeout=30)
    assert (r.stdout, r.returncode) == ("found the doctor\n", 3), r.stderr


def test_the_skill_looks_in_the_accounts_own_plugin_cache(tmp_path):
    plugin = tmp_path / "account" / "plugins" / "cache" / "m" / "p" / "1.0"
    (plugin / "skills" / "doctor").mkdir(parents=True)
    (plugin / "skills" / "doctor" / "doctor.sh").write_text("echo found the doctor\n")
    env = {"HOME": str(tmp_path), "PATH": "/usr/bin:/bin", "CLAUDE_CONFIG_DIR": str(tmp_path / "account")}
    r = subprocess.run(["/bin/sh", "-c", _block()], env=env, capture_output=True, text=True, timeout=30)
    assert r.stdout == "found the doctor\n", r.stderr


def _settings(tmp_path, uv=None):
    """The settings part of doctor.sh, with a stand-in for `uv tool run` and nothing else doctor.sh looks for."""
    d = tmp_path / "bin"
    d.mkdir()
    for tool in ("python3", "sh", "sed", "tr", "dirname"):
        (d / tool).symlink_to(shutil.which(tool))
    if uv is not None:
        (d / "uv").write_text(f'#!/bin/sh\n[ "$1" = tool ] || exit 0\n{uv}\n')
        (d / "uv").chmod(0o755)
    out = subprocess.run([str(d / "sh"), str(DOCTOR)], env={"HOME": str(tmp_path), "PATH": str(d)},
                         capture_output=True, text=True, timeout=30).stdout
    return out[out.index("\nsettings\n"):]


def test_the_settings_check_runs_on_this_plugin(tmp_path):
    part = _settings(tmp_path, 'echo "args: $*"; echo ok')
    assert f"args: tool run -q claude-plugin-settings check {ROOT}\n" in part
    assert "ok    settings — every value is valid" in part


def test_settings_that_cannot_be_read_are_said_so(tmp_path):
    part = _settings(tmp_path, 'echo "check_settings: settings.json is not valid JSON" >&2; exit 2')
    assert "FAIL  settings — could not be checked" in part and "marked FAULT" not in part
    assert "settings.json is not valid JSON" in part, part  # the reason itself


def test_a_fault_in_a_setting_is_still_marked(tmp_path):
    part = _settings(tmp_path, 'echo "    FAULT: 3 is not text"; echo "1 fault(s)"; exit 1')
    assert "FAULT: 3 is not text" in part and "FAIL  settings — a value above is marked FAULT" in part


@pytest.mark.parametrize("uv", [None, 'echo "error: Failed to fetch" >&2; exit 2'])
def test_without_uv_or_a_network_the_settings_are_said_to_be_unchecked(tmp_path, uv):
    part = _settings(tmp_path, uv)
    assert "info  settings — not checked" in part and "FAIL  settings" not in part
    assert uv is None or "Failed to fetch" in part
