"""install.sh: the page is installed only where Ghostty is, under both names of its address. Stand-in commands record the calls."""
import json, os, subprocess

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def run(tmp_path, os_name, ghostty):
    b = tmp_path / "bin"; b.mkdir(); home = tmp_path / "home"; home.mkdir()
    log = tmp_path / "log"; log.write_text("")
    for name, body in {"sessions": f'echo "sessions $*" >> {log}', "@service": f'echo "@service $*" >> {log}', "lsof": "exit 1",
                       "@devdomains": '[ "$1" = url ] && echo https://sessions.desk.example.com || true'}.items():
        (b / name).write_text(f"#!/bin/sh\n{body}\n"); (b / name).chmod(0o755)
    app = tmp_path / "Ghostty.app"
    if ghostty:
        app.mkdir()
    env = {"PATH": f"{b}:{os.environ['PATH']}", "HOME": str(home), "SESSIONS_OS": os_name, "SESSIONS_GHOSTTY_APP": str(app)}
    p = subprocess.run(["bash", os.path.join(ROOT, "install.sh")], env=env, capture_output=True, text=True)
    assert p.returncode == 0, p.stderr
    return log.read_text(), home / ".claude/sessions-tool/ui.json"


def test_with_ghostty_the_page_is_a_service_under_both_names(tmp_path):
    log, ui = run(tmp_path, "Darwin", True)
    assert "@service install sessions-ui com.petros.sessions-ui" in log and "@service route sessions 8797" in log
    assert json.loads(ui.read_text())["hosts"] == ["sessions.desk.example.com", "sessions.desk"]


def test_without_ghostty_only_the_command_is_installed(tmp_path):
    log, ui = run(tmp_path, "Linux", False)
    assert log == "sessions install\n" and not ui.exists()


def update(tmp_path, unit, running):
    """install.sh --update with two installed versions (0.9.10 and an older 0.9.9 another account still lists).
    unit: a page service is installed. running: the version folder the page's process runs, or None."""
    b = tmp_path / "bin"; b.mkdir(); home = tmp_path / "home"; home.mkdir()
    log = tmp_path / "log"; log.write_text("")
    folders = {}
    for v in ("0.9.9", "0.9.10"):
        f = tmp_path / "cache" / v
        (f / "bin").mkdir(parents=True)
        (f / "bin" / "sessions").write_text(f'#!/bin/sh\necho "{v} $*" >> {log}\n'); (f / "bin" / "sessions").chmod(0o755)
        folders[v] = str(f)
    listing = json.dumps([{"id": "sessions@toolhouse", "version": "0.9.10", "enabled": True, "installPath": folders["0.9.10"]},
                          {"id": "sessions@toolhouse", "version": "0.9.9", "enabled": True, "installPath": folders["0.9.9"]}])
    (tmp_path / "listing.json").write_text(listing)
    args = f"python3 {folders[running]}/bin/../sessions.py ui --port 8797" if running else ""
    for name, body in {"claude": f"cat {tmp_path / 'listing.json'}", "@service": f'echo "@service $*" >> {log}',
                       "lsof": f'[ -n "{args}" ] && echo 4242 || exit 1', "ps": f'echo "{args}"',
                       "@devdomains": '[ "$1" = url ] && echo https://sessions.desk.example.com || true'}.items():
        (b / name).write_text(f"#!/bin/sh\n{body}\n"); (b / name).chmod(0o755)
    (tmp_path / "Ghostty.app").mkdir()
    if unit:
        (home / "Library/LaunchAgents").mkdir(parents=True)
        (home / "Library/LaunchAgents/com.petros.sessions-ui.plist").write_text("")
    shim = home / ".local/bin"; shim.mkdir(parents=True)
    (shim / "sessions").write_text(f'#!/bin/sh\necho "shim $*" >> {log}\n'); (shim / "sessions").chmod(0o755)
    env = {"PATH": f"{b}:{os.environ['PATH']}", "HOME": str(home), "SESSIONS_OS": "Darwin",
           "SESSIONS_GHOSTTY_APP": str(tmp_path / "Ghostty.app")}
    p = subprocess.run(["bash", os.path.join(ROOT, "install.sh"), "--update"], env=env, capture_output=True, text=True)
    assert p.returncode == 0, p.stderr
    return log.read_text(), p.stdout


def test_update_points_the_command_at_the_newest_version_and_restarts_a_page_on_an_older_one(tmp_path):
    log, out = update(tmp_path, unit=True, running="0.9.9")
    assert log.startswith("0.9.10 install\n") and "0.9.9" not in log
    assert "@service install sessions-ui com.petros.sessions-ui" in log and "restarting the page" in out


def test_update_leaves_a_page_that_runs_the_newest_version(tmp_path):
    log, out = update(tmp_path, unit=True, running="0.9.10")
    assert log == "0.9.10 install\n" and "already runs" in out


def test_update_without_a_page_service_moves_only_the_command(tmp_path):
    log, out = update(tmp_path, unit=False, running=None)
    assert log == "0.9.10 install\n" and "no page service" in out
