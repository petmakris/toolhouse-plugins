# ide-review

A Claude Code plugin, installed as `ide-review@toolhouse`: ask
Claude on a PR diff line or a walkthrough step in IntelliJ, and on any diff in VS Code. Split out of glasshouse (formerly
claude-annotate) on 10 December 2026, as `claude-ide-review`, which Claude Code's validator flags as a reserved name,
hence `ide-review`.

- **Public plugin.** No machine, host, company or account names in code, tests or docs; `tests/test_repo.py` greps for the
  known ones.
- **Stands alone.** It depends on the webcompanion package (`webcompanion>=1.16.1`, named in `bin/ide-review-run` and `skills/ask_diff/install_hooks.sh`) and its
  daemon, and on nothing in glasshouse. No skill reaches into another plugin's folder; `/app-map`
  checks its drawings with `webcompanion draw check`.
- **Python 3.9+, standard library**, run by `bin/ide-review-run` under `uv run --with webcompanion`.
- `version` lives only in `.claude-plugin/plugin.json`. `toolhouse release ide-review` publishes it.

| Folder | What |
|---|---|
| `skills/` | ask_diff, walkthrough, show-diff, web_diff, pr-diff, app_map, doctor; each skill's tests sit beside it, shared ones in `skills/tests/` |
| `bin/ide-review` | the installer: `install vscode\|intellij\|all`, `check`, `install-cli` (links it into `~/.local/bin`); on PATH in a Claude session; builds from its own tree, never from another repo |
| `bin/ide-review-run` | the runner: `ide-review-run <skill>.<module>`, `root`, `python` |
| `hooks/` | the settings bridge (a `SessionStart` hook that hands the plugin's settings to commands as variables) |
| `ide-plugin/` | the IntelliJ half (Gradle, JDK 25); read its `CLAUDE.md` before deploying: it loads through a symlink into the Gradle sandbox, deployed with `./reload` |
| `vscode-plugin/` | the VS Code extension (`petros-makris.petros-makris-vscode`), built by `build.sh`, installed by `install.sh --build`; its markdown preview themes are in `markdown-themes/`; its editor colour theme holds only window colours and includes `dist/code-theme.json`, the vendored `code-theme/code-theme.json` that `build.sh` copies |
| `tests/` | the tool's own checks |

Tests: `uv run -q --python 3.12 --with-requirements requirements-test.txt python -m pytest -q` (4 workers, `-n 0` for
serial); `cd ide-plugin && ./gradlew test`; `cd vscode-plugin && npm ci && npm test`. `toolhouse test ide-review` runs the first.
 The suite has no browser tests and starts no daemon: keep it so.

**ask_diff, walkthrough and show-diff's comments are woken by a message from webcompanion, never by a watcher.** A
`Monitor` dies after 30 minutes at most. Each push calls `wc.wake_to` (`webcompanion.api`), which names
`CLAUDE_CODE_SESSION_ID` to the daemon; when a question is queued the daemon writes one message whose first line is
`WEBCOMPANION_EVENT skill=... sid=... event_id=...`, acked with `webcompanion ack` only. A session that is not running gets
nothing and its event stays queued; after a resume `webcompanion watch --kind <kind> --sid <sid>` hands out what is still
queued. The design is "Waking a session by message" in `webcompanion/docs/waking-a-session.md` of toolhouse (published in the toolhouse-plugins docs), and
`skills/tests/test_wake_wording.py` keeps the skills' wording to it. The IDE plugin never latches read-only on a
heartbeat's age. PAUSED is soft: it shows `DaemonSessionClient.NOT_LISTENING`, still sends questions, and goes back to
ACTIVE when a watcher beats or the listener is alive (`DaemonSessionClient.listening`). Only finished or cancelled is ENDED.

**Web diff.** `/web-diff` (`skills/web_diff`): `push.py` turns a git diff into items of the daemon's `web-diff` kind (each file whole, with
git's own line ranges) and `static/` is the page, with no framework and no build. Only `static/shiki/` and `static/code-theme.js` are built, by
`build/build.mjs` (`npm ci && npm run build`); do not edit them. `code-theme.js` is `@petmakris/code-theme` (the version pinned in
`build/package.json`): its black, its Dark+ colours lifted to 7:1 as a Shiki theme, and `readable()`, which lifts a colour on a changed line. `themes.js`
holds no code colour or contrast of its own; a new code-theme version is a pin change and a build. `static/rows.js`, `tree.js` and `themes.js` have no DOM and are tested under node.
A page of the files on disk has a follower, `live.py` (watchdog, one per page, held by a lock in the temp folder), which sends each
saved file and writes an edit made on the page (`static/edit.js`) only over the content the page was shown, by its hash; it ends with the session. `--pr` shows a pull request from GitHub without touching the checkout.

**Diff viewer.** The IntelliJ plugin has the same feature as `/web-diff` in an editor tab (`ide-plugin`, package
`com.petros.ireview.viewer`; its `CLAUDE.md` has the details). It reads a `/web-diff` session's items as the page does, sends
comments with the page's anchor and event text, and with no session diffs the files on disk with git. It has the page's
review features: Hide tests, Hide viewed, All and Unstaged, the settings at the right, and it follows `web_diff.point` and
answers `web_diff.here`. The page and the
viewer share their logic through case files: `skills/web_diff/tests/rows_cases.json`, `tree_cases.json`, `prose_cases.json`, `test_paths_cases.json` (which paths are
test code), and `static/imports.json`. Change one only together with both sides.

**App map.** `/app-map` (`skills/app_map`) builds a map of an application that the IntelliJ key Cmd+Shift+M shows
(`AppMapPromoter` puts it ahead of the stock "Move to another changelist" on the same key) over the editor with the open
file's part lit. Its files live outside every repo, in `~/.config/ide-review/app-map/<name>/` (`APP_MAP_HOME` moves
the root, a leading `~` in it is the home folder in Python and Java alike; tests always set it to a temp folder and use only the
made-up acme/shop project): `source.json` (Claude's and the user's) and the build's `map.json`, `top.svg` and `<part>.svg`.
`app_map.py` is `facts`, `check` and `build`; `map_svg` (from webcompanion) does all the layout and `convert.py` turns
its SVG into shapes the plugin paints with Java2D, failing on any element or class it does not know. The path matcher
exists twice, `skills/app_map/paths.py` and the plugin's `AppMapPaths`, and both run every case of
`skills/app_map/tests/match_cases.json`; `skills/app_map/tests/sample_map.json` is the exact `map.json` format, read by
the Java tests too. Change either file only together with the Java side. A map can span more repos (`repos` in
`source.json`, each part's optional `repo`): the build reads each checkout with its own CODEOWNERS, and the plugin matches a
file only against its own repo's parts, found by the checkout's origin remote (`AppMapFile.repoNameFor`). The overlay has
modes, picked by its header buttons or F, B, T, U, W: this file, the branch's changes against its base, the open tabs,
who uses the open file's classes, and the walkthrough's steps. `AppMapLights` decides what each mode lights and has no
IntelliJ imports; `AppMapSources` reads the files. No mode shows a number of files. A diff tab (a commit's, the changes view's) is a
virtual file of its own: `AppMapEditorFile` finds the file on disk behind any tab, and every mode and the pill go
through it. `AppMapEditorPill` puts the open
file's build module and CODEOWNERS teams in a pill at the top right of each editor on a mapped repo; a click opens the map.

**Adopt mode.** The plugin follows `webcompanion adopt` (its formats are in webcompanion's `docs/adopt.md`): it reads
`state.json` and `current.json` from `${XDG_STATE_HOME:-~/.local/state}/adopt/<sha1 of the git common dir>/<branch,
URL-quoted>/` and changes the adoption only by running `webcompanion adopt -C <root> next|undo|status`. It never runs
`git add`, never writes the index and never commits. `AdoptLocation`, `AdoptState` and `AdoptRanges` have no IntelliJ
imports and are tested on files the real command wrote (`src/test/resources/adopt/`); regenerate those when the format
changes. `AdoptWatch` watches the state folder with Java's `WatchService` (an event, not a timer): the IDE's own file watcher
reports a change only once the IDE window gets the focus.
Alt+N / Alt+P (`WalkthroughActions`) go to Adopt mode only while `AdoptService.ownsKeys()`.

**One key for "next".** A keymap may put the walkthrough's step on the same key as the stock next difference, search result
and changed line. `SteppingPromoter` then says which goes first (the list in front, a diff, the walkthrough, search results,
changes), and the IDE runs the first one that is enabled. A key without a walkthrough step on it is left as it is.

**Names kept on purpose, because users' files hold them:** the git-hook
marker `# claude-annotate: skills.ask_diff.sync` that `ask_diff` writes into a repository's `post-commit`, the IntelliJ
plugin id `com.petros.claude-ide-review` and its settings file `claude-ide-review.xml`, and the VS Code extension id.

**Settings.** The values a person may want different (the app map folder, the files a local PR diff leaves out, the
show-diff log) are Claude Code plugin settings, never edited in a skill: `userConfig` in `.claude-plugin/plugin.json`,
changed in `/config`, saved per computer in the account's `settings.json` under `pluginConfigs["ide-review@toolhouse"]`
(installed) or `["ide-review@inline"]` (`--plugin-dir`). A `SKILL.md` writes `${user_config.KEY}`; a reference file is read
with the Read tool and gets no filling in, so it names the setting instead. Programs get the values from the settings
bridge (`hooks/settings_bridge.py`, which writes `export NAME=value` for each key in `hooks/settings-env.json` and never
overrides a variable already set). `/doctor` runs `uvx claude-plugin-settings check` and prints each value with its source.
Tests: `skills/tests/test_plugin_structure.py`.
