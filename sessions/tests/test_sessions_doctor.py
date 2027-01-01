"""sessions doctor and sessions install, for a person who just installed the plugin: an empty home, no `sessions` on a plain
terminal's PATH, and a plugin that later moves (an update)."""
import json
import os
import shutil
import stat
import subprocess
import sys

import pytest

from sessions_testkit import ROOT, world  # noqa: F401

import sessions_doctor  # noqa: E402


@pytest.fixture
def fresh(world, monkeypatch, tmp_path):  # noqa: F811
    """A new person: bin dir and rc file in a temp home, a login shell whose PATH lacks the bin dir, and a fake
    `claude plugin list --json` that names this plugin."""
    bindir = tmp_path / "localbin"
    rc = tmp_path / "zshrc"
    rc.write_text("# my shell\n")
    monkeypatch.setenv("SESSIONS_BIN_DIR", str(bindir))
    monkeypatch.setenv("SESSIONS_RC", str(rc))
    monkeypatch.setenv("SESSIONS_LOGIN_PATH", "/usr/bin:/bin")
    monkeypatch.setenv("SESSIONS_GHOSTTY_APP", str(tmp_path))  # present
    plugins = tmp_path / "plugins.json"
    plugins.write_text(json.dumps([{"id": "sessions@market", "version": "1", "enabled": True, "installPath": ROOT}]))
    monkeypatch.setattr(sessions_doctor, "check_plugin", lambda: ("ok", "plugin", "fake"))
    monkeypatch.setattr(sessions_doctor, "check_claude", lambda: ("ok", "claude", "fake"))
    return {"bin": bindir, "rc": rc, "plugins": plugins, "tmp": tmp_path}


def statuses(capsys):
    out = capsys.readouterr().out
    return out, {line.split()[1]: line.split()[0] for line in out.splitlines() if line.split() and line.split()[0] in
                 ("ok", "fix", "warn", "FAIL")}


def test_doctor_on_a_fresh_computer_marks_the_fixes_and_changes_nothing(fresh, capsys):
    assert sessions_doctor.run(fix=False) == 1
    out, st = statuses(capsys)
    assert st["command"] == "fix" and st["path"] == "fix"
    assert "run `sessions install`" in out
    assert not fresh["bin"].exists()
    assert fresh["rc"].read_text() == "# my shell\n"


def test_install_writes_the_command_and_the_path_line_once(fresh, capsys, monkeypatch):
    assert sessions_doctor.run(fix=True) == 0
    out, st = statuses(capsys)
    assert st["command"] == "ok" and st["path"] == "ok", out
    shim = fresh["bin"] / "sessions"
    assert shim.stat().st_mode & stat.S_IXUSR
    rc = fresh["rc"].read_text()
    assert rc.count(sessions_doctor.MARK) == 1 and str(fresh["bin"]) in rc
    # a second install changes nothing
    assert sessions_doctor.run(fix=True) == 0
    assert fresh["rc"].read_text() == rc
    # the command runs this plugin from a plain environment
    r = subprocess.run([str(shim), "--help"], capture_output=True, text=True,
                       env={"PATH": "/usr/bin:/bin:" + os.path.dirname(sys.executable), "HOME": str(fresh["tmp"])})
    assert r.returncode == 0 and "doctor" in r.stdout


def test_the_command_finds_the_plugin_again_after_an_update_moves_it(fresh, capsys, tmp_path):
    sessions_doctor.run(fix=True)
    capsys.readouterr()
    shim = fresh["bin"] / "sessions"
    gone = tmp_path / "old-version"
    shim.write_text(shim.read_text().replace("SESSIONS_PLUGIN='%s'" % sessions_doctor.PLUGIN, "SESSIONS_PLUGIN='%s'" % gone))
    fake = tmp_path / "fakebin"
    fake.mkdir()
    (fake / "claude").write_text("#!/bin/sh\ncat '%s'\n" % fresh["plugins"])
    (fake / "claude").chmod(0o755)
    env = {"PATH": "%s:/usr/bin:/bin:%s" % (fake, os.path.dirname(sys.executable)), "HOME": str(tmp_path)}
    r = subprocess.run([str(shim), "--help"], capture_output=True, text=True, env=env)
    assert r.returncode == 0 and "doctor" in r.stdout, r.stderr
    assert "SESSIONS_PLUGIN='%s'" % ROOT in shim.read_text()  # remembered for next time


def test_the_command_says_how_to_install_when_the_plugin_is_gone(fresh, capsys, tmp_path):
    sessions_doctor.run(fix=True)
    capsys.readouterr()
    shim = fresh["bin"] / "sessions"
    shim.write_text(shim.read_text().replace("SESSIONS_PLUGIN='%s'" % sessions_doctor.PLUGIN, "SESSIONS_PLUGIN='/nowhere'"))
    fake = tmp_path / "fakebin"
    fake.mkdir()
    (fake / "claude").write_text("#!/bin/sh\necho '[]'\n")
    (fake / "claude").chmod(0o755)
    env = {"PATH": "%s:/usr/bin:/bin:%s" % (fake, os.path.dirname(sys.executable)), "HOME": str(tmp_path)}
    r = subprocess.run([str(shim), "sessions"], capture_output=True, text=True, env=env)
    assert r.returncode == 1 and "/plugin install sessions" in r.stderr


def test_install_never_overwrites_another_program_named_sessions(fresh, capsys):
    fresh["bin"].mkdir()
    other = fresh["bin"] / "sessions"
    other.write_text("#!/bin/sh\necho someone else\n")
    assert sessions_doctor.run(fix=True) == 1
    out, st = statuses(capsys)
    assert st["command"] == "FAIL"
    assert other.read_text() == "#!/bin/sh\necho someone else\n"


def test_a_link_to_this_plugin_counts_as_installed(fresh, capsys):
    fresh["bin"].mkdir()
    os.symlink(os.path.join(ROOT, "bin", "sessions"), str(fresh["bin"] / "sessions"))
    sessions_doctor.run(fix=False)
    _, st = statuses(capsys)
    assert st["command"] == "ok"


def test_the_bin_wrapper_runs_through_a_link(tmp_path):
    link = tmp_path / "sessions"
    os.symlink(os.path.join(ROOT, "bin", "sessions"), str(link))
    r = subprocess.run([str(link), "--help"], capture_output=True, text=True)
    assert r.returncode == 0 and "install" in r.stdout
