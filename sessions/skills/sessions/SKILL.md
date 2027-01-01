---
name: sessions
description: The Claude Code sessions of this computer - list the live sessions, open any session in a Ghostty tab, stop one, read its last turns, name this session. Use when the user says "/sessions", "which sessions are running", "open that session", "name this session". Also "which profile does this folder use", "which skills does this account get". Verbs - sessions, open, stop, tail, name, ui, profile.
argument-hint: "[sessions|open|stop|tail|name|ui|profile] ..."
allowed-tools:
  - Bash
---

# /sessions: the sessions of this computer

The CLI is `sessions`, on `PATH` in Claude Code sessions while this plugin is installed; `sessions install` puts it on a
plain terminal's `PATH` too, and `sessions doctor` checks the setup. `/sessions <verb> ...` runs `sessions <verb> ...` in Bash
and shows its output. `/sessions` with no arguments runs `sessions sessions`. Everything acts on this computer only.

| Verb | Does |
|---|---|
| `sessions sessions [--json]` | The live sessions: id, name, kind, state, where, folder. |
| `sessions open ID [--print]` | A Ghostty tab running `claude attach <exact id>`; `--print` gives the command line. |
| `sessions stop ID` | `claude stop` for a background session; an interactive one is refused. |
| `sessions tail ID [--turns N] [--json]` | The last turns of a session's transcript. |
| `sessions name WORDS` | Names this session; Claude Code shows the name from the next prompt. |
| `sessions ui` | Serves this computer's page (Sessions, Profiles, Compare logins, Skills) on loopback; `sessions ui url` prints its sign-in link. |
| `sessions profile ls\|show [FOLDER]\|set FOLDER NAME` | Which launch profile each folder's new sessions get, what a profile keeps, and setting it (`inherit` removes it). |

ID is the exact 8-hex id that `sessions sessions` shows. Exit codes: 0 done, 1 refused with one line on stderr, 2 bad
arguments.

## Naming a session

A prompt hook asks an unnamed interactive session to run `sessions name "<3 to 6 words>"` that say what the session works
on. Run the command by the full path the hook's line gives. A name the user set with `/rename` is never changed.

## Stepping in

`sessions open <id>` opens the session in a Ghostty tab running `claude attach <exact id>` in its folder. A tab that
already attaches it is focused instead, so there is never a second tab. `attach` only adds a viewer: the background
session stays the only writer. An interactive session in another terminal is refused with its pid. Without Ghostty,
`sessions open` prints the attach line.

## What sessions keeps

`$SESSIONS_HOME` (default `~/.claude/sessions-tool`, private to the user) holds the page's token and hosts (`ui.json`), the hook's
log, the names the hook hands over, and the Profiles and Skills files. The design is `docs/sessions.md`.
