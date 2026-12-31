---
name: fleet
description: The Claude Code sessions of this computer - list the live sessions, open any session in a Ghostty tab, stop one, read its last turns, name this session. Use when the user says "/fleet", "which sessions are running", "open that session", "name this session". Also "which profile does this folder use", "which skills does this account get". Verbs - sessions, open, stop, tail, name, ui, profile.
argument-hint: "[sessions|open|stop|tail|name|ui|profile] ..."
allowed-tools:
  - Bash
---

# /fleet: the sessions of this computer

The CLI is `fleet`, on `PATH` in Claude Code sessions while this plugin is installed; `fleet install` puts it on a
plain terminal's `PATH` too, and `fleet doctor` checks the setup. `/fleet <verb> ...` runs `fleet <verb> ...` in Bash
and shows its output. `/fleet` with no arguments runs `fleet sessions`. Everything acts on this computer only.

| Verb | Does |
|---|---|
| `fleet sessions [--json]` | The live sessions: id, name, kind, state, where, folder. |
| `fleet open ID [--print]` | A Ghostty tab running `claude attach <exact id>`; `--print` gives the command line. |
| `fleet stop ID` | `claude stop` for a background session; an interactive one is refused. |
| `fleet tail ID [--turns N] [--json]` | The last turns of a session's transcript. |
| `fleet name WORDS` | Names this session; Claude Code shows the name from the next prompt. |
| `fleet ui` | Serves this computer's page (Sessions, Profiles, Compare logins, Skills) on loopback; `fleet ui url` prints its sign-in link. |
| `fleet profile ls\|show [FOLDER]\|set FOLDER NAME` | Which launch profile each folder's new sessions get, what a profile keeps, and setting it (`inherit` removes it). |

ID is the exact 8-hex id that `fleet sessions` shows. Exit codes: 0 done, 1 refused with one line on stderr, 2 bad
arguments.

## Naming a session

A prompt hook asks an unnamed interactive session to run `fleet name "<3 to 6 words>"` that say what the session works
on. Run the command by the full path the hook's line gives. A name the user set with `/rename` is never changed.

## Stepping in

`fleet open <id>` opens the session in a Ghostty tab running `claude attach <exact id>` in its folder. A tab that
already attaches it is focused instead, so there is never a second tab. `attach` only adds a viewer: the background
session stays the only writer. An interactive session in another terminal is refused with its pid. Without Ghostty,
`fleet open` prints the attach line.

## What fleet keeps

`$FLEET_HOME` (default `~/.claude/fleet`, private to the user) holds the page's token and hosts (`ui.json`), the hook's
log, the names the hook hands over, and the Profiles and Skills files. The design is `docs/fleet.md`.
