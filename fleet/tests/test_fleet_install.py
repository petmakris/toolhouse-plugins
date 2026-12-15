"""install.sh: the page is installed only where Ghostty is, under both names of its address. Stand-in commands record the calls."""
import json, os, subprocess

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def run(tmp_path, os_name, ghostty):
    b = tmp_path / "bin"; b.mkdir(); home = tmp_path / "home"; home.mkdir()
    log = tmp_path / "log"; log.write_text("")
    for name, body in {"fleet": f'echo "fleet $*" >> {log}', "@service": f'echo "@service $*" >> {log}', "lsof": "exit 1",
                       "@devdomains": '[ "$1" = url ] && echo https://fleet.desk.example.com || true'}.items():
        (b / name).write_text(f"#!/bin/sh\n{body}\n"); (b / name).chmod(0o755)
    app = tmp_path / "Ghostty.app"
    if ghostty:
        app.mkdir()
    env = {"PATH": f"{b}:{os.environ['PATH']}", "HOME": str(home), "FLEET_OS": os_name, "FLEET_GHOSTTY_APP": str(app)}
    p = subprocess.run(["bash", os.path.join(ROOT, "install.sh")], env=env, capture_output=True, text=True)
    assert p.returncode == 0, p.stderr
    return log.read_text(), home / ".claude/fleet/ui.json"


def test_with_ghostty_the_page_is_a_service_under_both_names(tmp_path):
    log, ui = run(tmp_path, "Darwin", True)
    assert "@service install fleet-ui com.petros.fleet-ui" in log and "@service route fleet 8797" in log
    assert json.loads(ui.read_text())["hosts"] == ["fleet.desk.example.com", "fleet.desk"]


def test_without_ghostty_only_the_command_is_installed(tmp_path):
    log, ui = run(tmp_path, "Linux", False)
    assert log == "fleet install\n" and not ui.exists()
