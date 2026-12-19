# fleet

A Claude Code plugin: this computer's sessions, clusters of them with a manager, and a Ghostty tab into any one. Split
out of claude-annotate on 9 December 2026. The design, verbs, state and the gates measured before the
build are `docs/fleet.md`; a change that makes it untrue fixes that file in the same commit.

- **Public plugin.** No machine, host, company or account names in code, tests or docs.
- **Stdlib only, Python 3.9+.** Nothing to install for the plugin itself.
- **Only documented `claude` commands:** `agents --json`, `stop`, `rm`, `attach`, `--bg`, `--name`, `--settings`,
  `--permission-mode`; for Profiles and Skills also `plugin list --json` and `mcp list`; for a clean-up `mcp remove <name> -s user`. `mcp list` runs with Claude Code's documented `MCP_TIMEOUT` (10 s unless the environment sets it). Never `--resume` on a listed session; never read under an account folder's `jobs`,
  `daemon` or `sessions`.
- **One computer.** Nothing reaches another computer; `test_nothing_in_fleet_knows_another_computer_or_the_cut_parts`
  keeps them out.
- **The page is light only**, also when the computer is in dark mode.
- `version` lives only in `.claude-plugin/plugin.json`. `toolhouse release fleet` publishes it and writes the marketplace entry.
- `install.sh` runs the page as an always-on service on this computer. `.gitattributes` keeps it out of the plugin.
  `install.sh --update` is the tool's `on_change`: after `toolhouse sync` has updated the plugins, it points the
  `fleet` command at the newest installed plugin and restarts the page when the page runs an older plugin folder.

Tests: `uv run -q --python 3.12 --with-requirements requirements-test.txt python -m pytest -q` (4 workers; `-n 0` for
serial). `fleet_testkit.py` gives a fake `claude`, fake inbox sockets and transcript builders. The page's browser check is
`uv run --with playwright python tools/fleet_ui_e2e.py`, outside the suite.

