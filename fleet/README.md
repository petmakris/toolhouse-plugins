# fleet

A Claude Code plugin for the sessions of one computer: the live list, a name for every session, a Ghostty tab into any
one of them, and a local page for launch profiles, logins and skills.

[![Claude Code plugin](https://img.shields.io/badge/Claude%20Code-plugin-d97757?style=flat-square)](https://docs.claude.com/en/docs/claude-code/plugins)
[![Python 3.9+](https://img.shields.io/badge/python-3.9%2B-3776ab?style=flat-square)](#install)
[![No dependencies](https://img.shields.io/badge/dependencies-none-2f9e5b?style=flat-square)](#what-it-uses)
[![MIT](https://img.shields.io/badge/licence-MIT-1f2a3a?style=flat-square)](LICENSE)

## Install

Inside Claude Code:

```text
/plugin marketplace add petmakris/toolhouse-plugins
/plugin install fleet@toolhouse
! fleet install
```

Claude Code puts a plugin's commands on `PATH` only inside its own sessions. `fleet install` writes a small `fleet`
into `~/.local/bin` and adds that folder to the shell's `PATH`, so a plain terminal has it too; after a plugin update
the command finds the new copy by itself. `fleet doctor` checks Python, Claude Code, the plugin, the command, `PATH`
and Ghostty, and changes nothing. Ghostty is needed only for `fleet open`.

## What it does

- **Lists sessions.** `fleet sessions` prints what `claude agents --json` returns: id, name, kind, state, where it runs
  and its folder.
- **Names sessions.** A prompt hook asks an unnamed interactive session to name itself with `fleet name`, so
  `/resume` can find it again. A name given with `/rename` is never changed.
- **Opens a session.** `fleet open <id>` opens a Ghostty tab running `claude attach <exact id>`. Run again, it focuses
  the same tab.
- **Serves a page.** `fleet ui` serves a loopback page with the live Sessions list and the Profiles, Compare logins
  and Skills views.

## Verbs

```text
fleet sessions [--json]            the live sessions of this computer
fleet open <id> [--print]          step into a session in a Ghostty tab
fleet stop <id>                    stop a background session
fleet tail <id> [--turns N]        the last turns of a session's transcript
fleet name WORDS                   name this session (run inside it)
fleet ui [url]                     serve the page, or print its sign-in link
fleet profile ls | show | set      which launch profile each folder's new sessions get
fleet doctor | install             check, and fix, this computer's setup
```

`<id>` is the exact 8-hex id `fleet sessions` shows. Exit codes: 0 done, 1 refused (one line on stderr), 2 bad
arguments.

### The page

- **Sessions:** the live list, with Open and Stop for each session.
- **Profiles:** tick the tools you need and get the folder and the start command; check what a folder gives with each
  start command; move folders between launch profiles.
- **Compare logins:** the plugins, MCP servers and skills of every login side by side, as a grid of icons with
  filters. A cell that does not work opens its fixes: sign-in steps, hide in a profile, remove. Each change is saved
  only on Save.
- **Skills:** every skill and plugin each account loads, with switches per account.

The design, state and every flag: [docs/fleet.md](docs/fleet.md).

## What it uses

Only documented `claude` commands: `agents --json`, `stop`, `attach`, and for the page `plugin list --json` and
`mcp list`. Nothing under an account folder's `jobs`, `daemon` or `sessions` is read. There is no server, no account
and no dependency beyond Python 3.9; nothing leaves the computer.

## Develop

```text
uv run -q --python 3.12 --with-requirements requirements-test.txt python -m pytest -q
uv run --with playwright python tools/fleet_ui_e2e.py      # the page, in a real browser
```

MIT licence.
