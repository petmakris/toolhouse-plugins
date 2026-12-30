# Petros Makris — VS Code Extension

Personal VS Code customizations packaged as a single sideloadable extension. Replaces the older single-trick `petros-makris-theme` and the MPE-CSS-overwrite hacks.

## What's included

- **Editor color theme** — "Petros Makris" (dark, IntelliJ Darcula derivative). Picked from the standard Color Theme dialog (`Cmd+K Cmd+T`).
- **Markdown preview theme switcher** — command **Petros: Set Markdown Preview Theme** (`Cmd+Shift+P`). Five themes (Ink & Slate Light, Ink & Slate Dark, Dracula Mono, Rose Pine Mono, Neon Mono).
- **Branch-diff URI handler and multi-file diff editor** — driven by `ide-review-run`'s `show-diff` skill; opens two revs (or the worktree) of a checkout as one scrollable diff, with a sidebar file list.
- **Per-line comment review on an open diff** — click any line in a diff opened this way to ask Claude a question inline; replies land as threaded comments, polled from the `webcompanion` daemon.

The extension owns its slot in `markdown.styles` (entries whose path contains `petros-makris.petros-makris-vscode-`); other entries are left untouched.

## Install

```bash
./install.sh
```

This uninstalls the legacy `petros-makris.petros-makris-theme` if present and installs the new unified extension from the built `.vsix` (gitignored; built on first install if missing).

If you've changed sources and want to rebuild before installing:

```bash
./install.sh --build
```

## Switch markdown theme

1. `Cmd+Shift+P` → **Petros: Set Markdown Preview Theme**
2. Pick one of the 5 themes
3. Reopen any open Markdown previews to see the change

The chosen theme is remembered across VS Code restarts and across extension version bumps (the activation handler refreshes the absolute path on startup, so version-drift doesn't break the setting).

## Rebuild after editing

After editing `src/extension.js`, `package.json`, or any CSS file in `markdown-themes/`:

```bash
./build.sh                              # produces a new petros-makris-vscode.vsix
./install.sh               # installs it (no --build needed; build was just run)
```

Bump the `version` in `package.json` if you want VS Code to detect it as a new version (otherwise `--force` overwrites in place).

## Code in the Markdown preview

Every preview theme ends with the code theme: `build.sh` writes `dist/markdown-themes/<theme>.css` as the theme's CSS, then the
vendored `@petmakris/code-theme` (`code-theme/code.css`, version in `code-theme/VERSION`), then `markdown-themes/code-theme-map.css`.
Code blocks and inline code are black in the package's Dark+ colours whichever theme is chosen; the map binds the preview's
highlight.js classes to the package's variables. `code-theme/code-theme.json` is the same theme as a Shiki/TextMate theme.
To upgrade: replace the two files and `VERSION` from the package's `dist/`.

The editor colour theme (`themes/Petros-Makris-color-theme.json`) holds only the window's colours. Its code colours come from the
same package: the file includes `../dist/code-theme.json`, which `build.sh` copies from `code-theme/code-theme.json`. Comments are
#76a561 and every code colour is at least 7:1 on the editor's black.

## Uninstall

```bash
./uninstall.sh
```

This does **not** clean `markdown.styles` in your user settings — edit `settings.json` if you want to remove the entry the extension added.

## File layout

```
vscode-plugin/
  package.json                    manifest (themes + commands)
  src/extension.js                command + activation handler
  src/diff.js                     branch-diff URI handler, multi-file diff editor, file-list sidebar
  src/reviewComments.js           per-line comment threads on an open diff (CommentController)
  src/webcompanionClient.js       HTTP client for the webcompanion daemon
  src/webcompanionConfig.js       reads webcompanion's bind/port from its config file
  themes/Petros-Makris-color-theme.json  the editor color theme: window colours, code colours included from dist/code-theme.json
  test/                           mocha unit tests for the src/ modules above
  build.sh                        copy CSS + run vsce package
  install.sh, uninstall.sh        install and remove the built extension
  petros-makris-vscode.vsix       gitignored build output
  dist/                           gitignored; build output staging
```

## IntelliJ markdown themes

This extension does not affect IntelliJ.
