# sessions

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
/plugin install sessions@toolhouse
! sessions install
```

Claude Code puts a plugin's commands on `PATH` only inside its own sessions. `sessions install` writes a small `sessions`
into `~/.local/bin` and adds that folder to the shell's `PATH`, so a plain terminal has it too; after a plugin update
the command finds the new copy by itself. `sessions doctor` checks Python, Claude Code, the plugin, the command, `PATH`
and Ghostty, and changes nothing. Ghostty is needed only for `sessions open`.

## What it does

- **Lists sessions.** `sessions sessions` prints what `claude agents --json` returns: id, name, kind, state, where it runs
  and its folder.
- **Names sessions.** A prompt hook asks an unnamed interactive session to name itself with `sessions name`, so
  `/resume` can find it again. A name given with `/rename` is never changed.
- **Opens a session.** `sessions open <id>` opens a Ghostty tab running `claude attach <exact id>`. Run again, it focuses
  the same tab.
- **Serves a page.** `sessions ui` serves a loopback page with the live Sessions list and the Profiles, Compare logins
  and Skills views.

## Verbs

```text
sessions sessions [--json]            the live sessions of this computer
sessions open <id> [--print]          step into a session in a Ghostty tab
sessions stop <id>                    stop a background session
sessions tail <id> [--turns N]        the last turns of a session's transcript
sessions name WORDS                   name this session (run inside it)
sessions ui [url]                     serve the page, or print its sign-in link
sessions profile ls | show | set      which launch profile each folder's new sessions get
sessions doctor | install             check, and fix, this computer's setup
```

`<id>` is the exact 8-hex id `sessions sessions` shows. Exit codes: 0 done, 1 refused (one line on stderr), 2 bad
arguments.

### The page

- **Sessions:** the live list, with Open and Stop for each session. Stop asks for a second press within 5 s; Escape or
  a press elsewhere takes it back.
- **Profiles:** one grid, the tools down the side and the profiles across the top, each profile's folders under its
  name. A cell is added (solid), from the login (pale) or off (ring); a click moves it on, Save commits and pushes. Save
  and every read (Read again, coming back to the page) keep the page's own cells on the newest lists, so a change saved
  in another tab stays. A folder chip moves its folder; + adds a folder that has no profile.
- **Compare logins:** the plugins, MCP servers and skills of every login side by side, as a grid of icons with
  filters. A cell that does not work opens its fixes: sign-in steps, hide in a profile, remove. Each change is saved
  only on Save.
- **Skills:** every skill and plugin each account loads, with switches per account.

The design, state and every flag: [docs/sessions.md](docs/sessions.md).

## What it uses

Only documented `claude` commands: `agents --json`, `stop`, `attach`, and for the page `plugin list --json` and
`mcp list`. Nothing under an account folder's `jobs`, `daemon` or `sessions` is read. There is no server, no account
and no dependency beyond Python 3.9; nothing leaves the computer.

## Develop

```text
uv run -q --python 3.12 --with-requirements requirements-test.txt python -m pytest -q
uv run --with playwright python tools/sessions_ui_e2e.py      # the page, in a real browser
```

MIT licence.
