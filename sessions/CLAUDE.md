# sessions

A Claude Code plugin: this computer's sessions, a name for every unnamed one, and a Ghostty tab into any one. Split
out of claude-annotate on 9 December 2026; the groups-of-sessions feature (manager, watcher, Stop hooks) was removed on 31 December
2026 (0.10.0), and the tool took the name of its page, `sessions`, on 1 January 2027 (0.11.0). The design, verbs and state are
`docs/sessions.md`; a change that makes it untrue fixes that file in the same commit.

- **Public plugin.** No machine, host, company or account names in code, tests or docs.
- **Stdlib only, Python 3.9+.** Nothing to install for the plugin itself.
- **Only documented `claude` commands:** `agents --json`, `stop`, `attach`; for Profiles and Skills also `plugin list --json` and `mcp list`; for a clean-up `mcp remove <name> -s user`. `mcp list` runs with Claude Code's documented `MCP_TIMEOUT` (10 s unless the environment sets it). Never `--resume` on a listed session; never read under an account folder's `jobs`,
  `daemon` or `sessions`. That is why the tool's own state folder is `~/.claude/sessions-tool`, never `~/.claude/sessions`.
- **One computer.** Nothing reaches another computer; `test_nothing_in_sessions_knows_another_computer_or_the_cut_parts`
  keeps them out, and keeps the removed feature's words and module names out too.
- **The page is light only**, also when the computer is in dark mode.
- `version` lives only in `.claude-plugin/plugin.json`. `toolhouse release sessions` publishes it and writes the marketplace entry.
- `install.sh` runs the page as an always-on service on this computer, at `https://sessions.<machine>` (route `sessions`, service unit `sessions-ui`). `.gitattributes` keeps it out of the plugin.
  `install.sh --update` is the tool's `on_change`: after `toolhouse sync` has updated the plugins, it points the
  `sessions` command at the newest installed plugin and restarts the page when the page runs an older plugin folder.

Tests: `uv run -q --python 3.12 --with-requirements requirements-test.txt python -m pytest -q` (4 workers; `-n 0` for
serial). `sessions_testkit.py` gives a fake `claude` and transcript builders. The page's browser check is
`uv run --with playwright python tools/sessions_ui_e2e.py`, outside the suite.

