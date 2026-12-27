# ide-review

A Claude Code plugin that puts review questions where you read code: ask Claude on a line of a pull request's diff or on a
step of a code walkthrough in IntelliJ, and on any diff in VS Code. The answer appears under the line of the diff, or under the step in the Walkthrough panel.

| Skill | What it does |
|---|---|
| `/ask-diff` | Click a line of a GitHub PR's diff in IntelliJ and ask; the answer threads under the line |
| `/walkthrough` | Claude answers a codebase question as ordered steps; IntelliJ walks you through them (Alt+N next, Alt+P back, Alt+A ask, Alt+X close) |
| `/pr-diff` | Open a PR's diff in the IntelliJ window whose checkout has the PR's branch |
| `/show-diff` | Every changed file of a branch, or any two revisions, as one scrollable diff in VS Code; ask on a line |
| `/web-diff` | Any diff as a full-window web page: both sides edge to edge, full screen, comments on a line; no IDE needed |
| Diff Viewer (IntelliJ, ⌘I) | The same diff inside IntelliJ: two of the IDE's own editors edge to edge, the file tree over the code, comments of a `/web-diff` session, full screen; with no session, the files on disk against the fork point, HEAD or a revision |
| `/app-map` | A map of the whole application; IntelliJ's Cmd+Shift+M shows it over the editor with the open file's part lit |
| `/doctor` | Check this machine can run the plugin, and install the daemon |

### The diff viewer in IntelliJ

The action **Diff Viewer** (Find Action, the Git menu, ⌘I on the Mac keymaps) opens one editor tab per project. The
right side is the real file: typing, completion, go to definition, undo and saving are the IDE's. It shows the newest
`/web-diff` session of the checkout, with its conversations, or git with no Claude session; the source button at the
right of the bar switches between them.

| Key | Does |
|---|---|
| ⌥⌘↓ / ⌥⌘↑ | Next or previous change; past the last one, the next file |
| ⌘0 | The file tree over the code; typing filters it |
| ⇧⌘F12 | Full screen; the bar shows when the mouse reaches the top edge |
| ⌘+ / ⌘− | Text size of the viewer only |
| ✓ on the bar | Viewed, and the next file to read |
| A click on a line number | A comment under that line; Enter sends it, Shift+Enter is a new line, Esc closes it |

The viewer has the review features of the `/web-diff` page:

- **Hide tests** and **Hide viewed**, at the top of the file tree and in the settings. A hidden file leaves the tree, the
  counts and next and previous. A file with unsaved text stays. Hide viewed is on from the start, Hide tests off; both are
  kept per checkout.
- **Viewed.** The tick before a file in the tree marks it as viewed or takes the mark off. A viewed file whose content
  changes comes back by itself. Unmark all viewed, in the settings, takes every mark off and is Undo until the settings close.
- **All** and **Unstaged** on the bar, each with its number of files: everything since the base, or only what is not
  staged, against what is staged. Staging a file, also in a terminal, takes it out of Unstaged at once.
- **Settings**, the gear on the bar: the two switches with their counts, Unmark all viewed, line numbers, text size and
  the keys as the keymap has them. Esc or a click outside closes them.
- **Claude points at code.** `web_diff.point` opens the file in the viewer while it shows that session, frames the lines
  until a click in the code and brings the viewer's tab to the front. `web_diff.here` reads where the reader is in the
  viewer, as on the page.

### Adopt mode in IntelliJ

`webcompanion adopt` (webcompanion 1.20 and later) brings a source branch into your branch one step at a time, as
unstaged changes. The IntelliJ plugin follows it for the project's branch with no skill and no daemon:

- The **Adopt** tool window lists the steps with their state (pending, applied, conflict, declined), marks the current
  one, and shows its reason and files. **Next** runs `webcompanion adopt next`, **Back** runs `webcompanion adopt undo`.
- The current step's changed ranges are tinted in your files, and its reason sits above them as a block. Alt+N and Alt+P
  move between those ranges while an adoption is open and no walkthrough is loaded, or while the Adopt window shows.
- A file the step left with conflict markers opens in the platform's three-way merge (yours, the step before, this
  step), built from the snapshot files the command keeps. The result goes into your file. The plugin never writes the git
  index and never commits: staging is how you accept a change.
- A step brought in from a terminal or from Talk shows at once: the plugin watches the command's state folder,
  `${XDG_STATE_HOME:-~/.local/state}/adopt/`, also while the IDE window does not have the focus.

## Requirements

- **`uv` on your `PATH`** (`brew install uv`, or `curl -LsSf https://astral.sh/uv/install.sh | sh`). Every skill that
  talks to the daemon runs under `uv`, which fetches the `webcompanion` package (1.16.1 or newer) on first use.
- **`python3` 3.9 or newer** on your `PATH`, standard library only: there is nothing to `pip install`.
- **`bash` and `curl`**, and **`node`** to build or test the VS Code extension. macOS or Linux; Windows is not supported.
- **The webcompanion daemon**, a separate always-on service (`uv tool install webcompanion && webcompanion install-service`,
  from [pypi.org/project/webcompanion](https://pypi.org/project/webcompanion/)). `/ask-diff`, `/walkthrough`, `/web-diff` and
  `/show-diff`'s per-line comments need it; `/show-diff`'s read-only diff and `/app-map` do not.
- **An IDE half** for each editor you use, see below.

## Install

```text
/plugin marketplace add petmakris/toolhouse-plugins
/plugin install ide-review@toolhouse
```

A skill is invoked as `ide-review:<skill>`; the short `/ask-diff` form works while no other plugin has a skill of that
name. Settings (`/config`): the app map folder, the files a local PR diff leaves out, the show-diff review log.
`/doctor` checks the machine and prints each setting with where its value came from.

### The `ide-review` command

`bin/ide-review` installs and checks both IDE halves from the tree it lives in: `ide-review install vscode|intellij|all`,
`ide-review check [vscode|intellij]` (exit 1 when an installed IDE lacks its half), `ide-review install-cli`, `ide-review root`.
Inside Claude Code it is on PATH once the plugin is installed. In a plain shell, run `install-cli` once (from a checkout:
`bin/ide-review install-cli`); it links the command into `~/.local/bin`. After a plugin update moves the install folder,
run it again. An IDE that is not installed is skipped, not failed.

### IntelliJ

For `/ask-diff`, `/walkthrough`, `/pr-diff` and `/app-map`. Build it from `ide-plugin/` (JDK 25; see
`ide-plugin/README.md`):

```text
ide-review install intellij    # builds from this tree and puts a copy in the IDE's plugin folder; then restart IntelliJ
cd ide-plugin && ./reload      # for development: links the plugin into the IDE's config folder instead
```

or `./gradlew buildPlugin` and install the zip from `build/distributions/` with Settings, Plugins, Install Plugin from Disk.

### VS Code

For `/show-diff`:

```text
ide-review install vscode            # builds the .vsix with build.sh (needs node), then `code --install-extension`
```

Quit and relaunch VS Code afterwards: a reloaded window keeps running the version it already loaded.

## Tests

```text
uv run -q --python 3.12 --with-requirements requirements-test.txt python -m pytest -q     # the skills' suites
cd ide-plugin && ./gradlew test                                                           # IntelliJ plugin
cd vscode-plugin && npm ci && npm test                                                    # VS Code extension
```

No test drives a browser or needs the daemon running.

## Licence

MIT, see [LICENSE](LICENSE).
