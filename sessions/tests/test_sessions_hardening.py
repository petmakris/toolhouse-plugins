"""Hardening: who can read the store, and the small fixes around it."""
import json
import os
import shutil
import stat
import subprocess

import pytest

from sessions_testkit import ROOT, sessions, world  # noqa: F401

import sessions_page  # noqa: E402


def mode(path):
    return stat.S_IMODE(os.stat(path).st_mode)


# ---------------------------------------------------------------- the store is private

def test_the_home_and_its_files_are_private_and_a_loose_store_is_tightened(world):
    home = world.sessions_home
    os.makedirs(home)
    os.chmod(home, 0o755)
    for name in ("ui.json", "hooks.log"):
        with open(os.path.join(home, name), "w") as f:
            f.write("")
        os.chmod(os.path.join(home, name), 0o644)
    sessions.private_home()
    assert mode(home) == 0o700
    assert [mode(os.path.join(home, n)) for n in ("ui.json", "hooks.log")] == [0o600] * 2


def test_a_new_store_is_created_private_with_its_wal_files_and_log(world):
    shutil.rmtree(world.sessions_home, ignore_errors=True)
    old = os.umask(0o022)  # a permissive umask must not matter
    try:
        sessions.log_line("hello")
        sessions_page.ui_token()
    finally:
        os.umask(old)
    home = world.sessions_home
    assert mode(home) == 0o700
    names = [n for n in os.listdir(home) if n.startswith(("hooks.log", "ui.json"))]
    assert {"hooks.log", "ui.json"} <= set(names)
    assert all(mode(os.path.join(home, n)) == 0o600 for n in names), {n: oct(mode(os.path.join(home, n))) for n in names}


def test_a_transcript_line_longer_than_a_megabyte_is_still_read_whole():
    from sessions_tail import records
    import tempfile
    big = {"type": "user", "message": {"role": "user", "content": "x" * (1 << 21)}}
    with tempfile.NamedTemporaryFile("w", suffix=".jsonl", delete=False) as f:
        f.write(json.dumps(big) + "\n" + json.dumps({"type": "assistant", "n": 2}) + "\n")
    try:
        got, end = records(f.name)
    finally:
        os.unlink(f.name)
    assert [r["type"] for r in got] == ["user", "assistant"] and len(got[0]["message"]["content"]) == 1 << 21
