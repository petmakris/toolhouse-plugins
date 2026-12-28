# ide-review plugin — instructions for Claude

## Deploying a change to the user's IntelliJ

The user's IntelliJ loads this plugin through a **symlink into the Gradle
sandbox**, not through an installed zip:

    ~/Library/Application Support/JetBrains/IntelliJIdea<version>/plugins/ide-review
      -> ide-plugin/.intellijPlatform/sandbox/ide-review/IU-<build>/plugins/ide-review

**Never tell the user to install a zip from disk.** "Settings → Plugins → ⚙ →
Install Plugin from Disk" is wrong here and creates a second, real directory
that shadows the symlink — `./reload` then refuses to touch it and every later
change silently does nothing.

The command is always:

    cd ide-plugin && ./reload          # then the user restarts IntelliJ
    cd ide-plugin && ./reload --watch  # rebuild on save; user only ever restarts

`./reload --copy` puts a copy of the sandbox in the plugins folder instead of a symlink. It also replaces a real folder
there, which plain `./reload` leaves alone. `toolhouse sync` runs it by itself: the `on_change` of `ide-review/tool.json`
runs `./reload --copy` when a sync brings a new version of `ide-review/`, on a computer where `./reload --where` finds an
IntelliJ (exit 0). A computer with no IntelliJ skips it. The user still restarts IntelliJ to load the new jar.

Decision procedure when a change needs to reach the running IDE:

- The change is Java/Kotlin/resources in `ide-plugin/`
  - → run `./reload`
  - → then tell the user to **restart IntelliJ**. Plugin classes are not
    hot-swappable; without a restart the old ones stay loaded and the user will
    report that nothing changed.
- You only need to know the code compiles and tests pass
  - → `./gradlew test`. Do not run `./reload` — it is for deployment, not
    verification.
- The user asked for the installable artifact specifically
  - → `./gradlew buildPlugin`, zip lands in `build/distributions/`.
  - → **`buildPlugin` does NOT re-point the symlink.** It refreshes the
    sandbox, so it happens to work while the IDE build is unchanged, and
    silently loads a stale jar the moment the IDE upgrades and
    `prepareSandbox` starts writing to a new `IU-<build>` directory. Use
    `./reload` for anything the user is meant to see.

`./reload` prints which config directory it linked, e.g.

    ✓ IntelliJIdea2026.2 → IU-2026.2.1

and warns about other JetBrains config dirs still pointing into this repo —
those belong to IDE versions the user no longer runs.

## The two renderers behind the synthesis popup

`ThreadConversationView` picks one at construction (`tryCreateBrowser`), and they are
NOT interchangeable — a fix applied to the wrong one is invisible:

- `JBCefApp.isSupported()` is true → **`SynthesisBrowser`** → `SynthesisHtmlRenderer`
  - embedded Chromium. Full CSS, JS, `language-*` syntax highlighting via the
    bundled `resources/web/highlight.min.js`.
  - → this is what the user actually sees. Assume this path.
- else → **`MarkdownLinkRenderer`** into a `JEditorPane`
  - Swing HTML 3.2. No flexbox, no CSS variables, no `<h2>`, no lists, no
    tables — it regex-parses four markdown forms and nothing else.
  - → a fallback only. Do not spend design effort here.

Telling them apart from a screenshot: headings, bullets and tables render only
in the JCEF path.

`SynthesisHtmlRenderer` and `SynthesisAssets` have **no IntelliJ imports** and
are unit-tested directly. Keep it that way — colours and fonts arrive as a
`Theme`/`Tokens` record that `SynthesisBrowser` builds from
`EditorColorsScheme`, so the popup tracks the user's IDE theme.

## Verifying a UI change

Source-level assertions cannot see a rendering defect. `assertTrue(css.contains(
"overflow-wrap:anywhere"))` passes while identifiers split mid-token on screen.

For any change to `SynthesisHtmlRenderer.css()` or the theme:

1. Write the tests (they pin the contract, not the appearance) — `./gradlew test`.
2. Generate the **real** `toDocument()` output with a throwaway `Dump` class on
   `build/classes/java/main:build/resources/main:<commonmark jars>`.
3. Serve it and load it in Playwright. `file:` URLs are blocked, and a port may
   already be taken by another session — check the served bytes are yours
   before trusting the page.
4. Assert **computed styles and rects**, not source text: `getComputedStyle`
   for fonts and colours, `scrollWidth > clientWidth` for clipping,
   `getClientRects().length` for a wrapped inline element.
5. Screenshot and look at it.

Chromium gotcha that has bitten this file: its UA stylesheet declares
`pre{font-family:monospace}` **directly on the element**, and a direct
declaration beats an inherited one — so a `font-family` set on `body` is
silently ignored inside `<pre>` and must be restated on `pre code`.

## Swing gotcha: sizing a font in a panel

`JBUI.scaleFontSize(...)` returns an **int**. So this:

    label.setFont(JBFont.label().deriveFont(JBUI.scaleFontSize(15f)));

binds to `Font.deriveFont(int STYLE)`, not `deriveFont(float SIZE)`. Two silent
consequences, neither of which any test or compiler sees:

- the size is discarded — the text never grows, only the padding around it does;
- the number is read as a style bitmask, so `15` is `BOLD|ITALIC` and the text
  renders in italics nobody asked for.

Always size through **`JBUI.Fonts.label(float)`**, which has no int overload:

    label.setFont(JBUI.Fonts.label(15f));          // plain
    label.setFont(JBUI.Fonts.label(22f).asBold()); // bold

`ShortcutCatalogTest.thePanelNeverSizesAFontThroughDeriveFont` fails the build if
`deriveFont(` reappears in `ShortcutsPanel`.

The Walkthrough panel's bottom bar (`WalkthroughBar`: the ask field, the state line, previous, position, next,
copy, dismiss) is built without a project, so `WalkthroughBarTest` paints it. To see it, run

    WALKTHROUGH_BAR_PNG=<folder> ./gradlew test --tests '*WalkthroughBarTest'

which writes `walkthrough-bar-light.png` and `-dark.png` there. The colours are the New UI's, put into `UIManager`
by hand, and the icons are the platform's; the IDE's own look and feel does not load without an application. The
walkthrough draws nothing over the editor but its gutter badges: the step's text, its thread and every control are
in the panel.

The same lesson as the Chromium `<pre>` note above: the defect is invisible in
source and obvious in a screenshot. For a Swing panel there is no browser to
measure in — deploy with `./reload`, restart, and look at it.

## The diff viewer's parts (`com.petros.ireview.viewer`)

`FileTree`, `ViewerBar` and `Conversation` know nothing of the panes: each takes a small `Host`/`Handler` and a
`Supplier<Palette>` (`IdePalette::current` in the IDE). `FileGroups` and `MessageParts` have no IntelliJ imports and run
the web page's case files, `skills/web_diff/tests/tree_cases.json` and `prose_cases.json`. Call `restyle()` (or
`setMessages` again) after a theme or scheme change.

- The IDE's `JBHtmlPane` draws `<code>` at its own size, over any style sheet and over a `style` attribute. Inline code
  is therefore a `span.code`, sized in `pt`, the one unit the pane does not convert (`ProsePane`).
- The plain JUnit tests run with no application, so they test behaviour, not looks. The look was checked in a real IDE:
  a throwaway plugin whose `AppLifecycleListener.appStarted` paints each part into a PNG in the Light and Dark themes and
  exits, run with `runIde` under `xvfb-run` and `-Dsun.java2d.uiScale=2`. Painting a 1× layout into a 2× image instead
  loses spaces beside bold text and links; the IDE's test application has no theme and no icons.

## The diff viewer's panes and sources (`com.petros.ireview.viewer`)

Our own diff viewer, the IntelliJ half of `/web-diff`. Its design is the page (`skills/web_diff/`): when they differ in
logic, the shared cases decide.

- **Logic with no IntelliJ import:** `Rows`, `ImportFold`, `ImportRules`, `WordDiff`, `HunkEdit`, `LineFollow`, `Counts`,
  `Steps`, `DiffModel`, `Alignment`. They port `static/rows.js` and `static/edit.js`, and all three (the page under node,
  push.py, and `ViewerCasesTest`) answer `skills/web_diff/tests/rows_cases.json`. Change a case only together with both
  sides. The import rules are one file: the build copies `skills/web_diff/static/imports.json` into the jar.
- **Sources:** `DiffSource`, with `GitDiffSource` (the files on disk against HEAD, the fork point or a revision; no Claude
  session) and `WebDiffSource` over `WebDiffSessionClient` (a `/web-diff` session of the daemon). A live right side is the
  project's own `Document`.
- **`DiffPanes`** shows one file; `FileView` is one file on screen and owns everything added to its editors.
  - The project file's document is shared with the user's normal tab. Folds, highlighters and inlays go on the
    viewer's own editors only (`editor.getMarkupModel()`, never `DocumentMarkupModel`).
  - `setAutoCodeFoldingEnabled(false)` keeps the file's own method folding out of the viewer.
  - Rows line up by block inlays (`PadRenderer`) that `Alignment` computes. Any other block inlay counts in it, so a
    component under a line (`DiffPanes.addUnder`) keeps both sides lined up.
  - Typing on the right updates the rows in the document listener at once (`HunkEdit`). 300 ms after the last change,
    `ComparisonManager` settles them off the UI thread, and the new model is built there too. Above
    `FileView.FOLLOW_AT_ONCE` (3000) lines only the settled diff moves the rows, so a keystroke never waits for a whole-file pass.
  - Typing into a large Java file can take about 100 ms per keystroke in the IDE itself: Suggested Refactoring copies the
    whole PSI file in a read action the write waits for. The harness measured it in the IDE's own tab with no viewer open
    (`doctiming`); it is not the viewer's.
  - The left editor keeps a vertical scroll bar of 0 px. With none at all its gutter stops following the scroll. Both
    viewports use `SIMPLE_SCROLL_MODE`, as `DiffUtil.disableBlitting` does.
  - APIs that are not plain public platform API: `DiffDrawUtil` (the diff colours; used by IntelliJ's own diff, no
    stable alternative) and `EditorEmbeddedComponentManager` (impl package, for components under a line).

### The viewer (`DiffViewer`, in its editor tab)

- **Tab:** `ViewerFile` (a light virtual file, one per project, held by `ViewerService`), opened by
  `ViewerEditorProvider` as a `ViewerTab` that holds the `DiffViewer`. Closing the tab disposes everything: editors,
  inlays, the session client, the source. The harness counts 0 editors left after `vclose`.
- **Which source first:** a session newer than the one that was newest when the remembered source was chosen
  (`ViewerMemory.Checkout.newest`), else the remembered source, else the newest session, else git against the fork point
  (`Sources.first`). A `/web-diff` run since the viewer was last used is what the reader wants to see.
- **Surface, measured at 2560×1440 with the tool windows closed** (viewer 2480×1324): gap 0 px, bar 28 px, code 95.7 %
  of the viewer with numbers on; full screen 97.8 %. Each gutter is only as wide as its numbers and 5 px more (30 px for
  three digits at 13 pt; 2 px glues a number to a line that starts at the first column): `ViewerEditor.fitGutter` cuts the gutter's viewport after the numbers, because
  the New UI keeps a gap and a separator after them that no setting removes (`EditorGutterLayout`); the free-painter areas
  are off (`EditorGutterFreePainterAreaState.HIDE`). A line is at most 1.5 times the text size high, as the page's rows
  (`ViewerEditor.fitLines` lowers the scheme's line spacing for the viewer's editors only). The right scroll bar stands
  over the code and takes no width.
- **Against the page** (Chromium, the page's own measure of `#code`; the viewer's from the harness's `vlisted`), rows and
  columns a side:

  | Text size | Page, full screen | Viewer, full screen | Page, window | Viewer, tab |
  |---|---|---|---|---|
  | 12 | 78 × 175 | 80 × 178 | 73 × 175 | 72 × 172 |
  | 13 | 72 × 162 | 75 × 156 | 67 × 162 | 68 × 151 |

  The window is 2560×1440; the browser's viewport is 2560×1353 and the tab 2480×1324 (the IDE's tool window bars take 80
  px of width). On Linux the editor rounds a character's advance to whole pixels: 7.2 px becomes 7 at 12 and 7.8 becomes
  8 at 13, so 13 loses columns. With the registry key `editor.text.fractional.metrics` on, 13 gives 160 columns in full
  screen. It is a setting of the whole IDE, so the viewer leaves it alone.
- **Ways in:** the action `com.petros.ireview.viewer.Open` ("Diff Viewer": Find Action, the Git main menu, ⌘I on the Mac
  keymaps). ⌘I was the closest to free: on the Mac it is bound only to the Database view's Properties action. It is in
  the owner's shared keymap (`review.diff-viewer`). A session that starts while
  the viewer is open shows in the source button's list (`Sources`, fed by every discovery poll of
  `WebDiffSessionClient`); nothing opens by itself.
- **Keys inside the viewer:** `ViewerActions.InViewer` actions use the keys of the IDE's own actions
  (`use-shortcut-of` NextDiff, PreviousDiff, EditorIncreaseFontSize, EditorDecreaseFontSize, HideAllWindows) or their own
  (⌘0 for Files), are off outside the viewer, and `ViewerPromoter` (registered `order="last"`, so it decides) puts them
  first while `DiffViewer.KEY` is in the data context. The body (`DiffViewer.Body`, a `UiDataProvider`) gives that key
  and gives the focused side's editor as `FILE_EDITOR` (through `TextEditorProvider`), without which undo and redo find
  no editor in the viewer.
- **Conversations:** `Talks` places `Conversation` cards with `DiffPanes.addUnder`; `TalkPlaces` (no IntelliJ import)
  decides where each stands and whether it is open, as the page's `placeThreads` and `isShut`. A comment is sent as the
  page sends it (`WebDiffSessionClient.say`: `api/submit`, then the reader's words into `threads/<anchor>`). A card's
  box takes the focus only once the card is on screen (`Talks.focus` retries), or typing would go into the code.
- **Review features, as the page's** (`skills/web_diff/SKILL.md`, "The page"; `page.js` `isOut`, `beyond`, `nearest`,
  `arrange`, `setView`, `pointed`):
  - **Hide tests** and **Hide viewed**, chips at the top of the tree (`Chip`) and switches in the settings. A hidden file
    leaves the tree, the counts and next and previous (file and change, `Steps.beyond` and `nearest`); a file with
    unsaved text is never hidden, and a link or a point still opens a hidden file (the bar then shows "–/46").
    `TestPaths` ports the page's `isTest`; both run `skills/web_diff/tests/test_paths_cases.json`.
  - **Viewed** marks are kept per source and per view; the tick in the tree sets one; a file whose content changed is not
    viewed any more (its version changed). Unmark all viewed becomes Undo until the settings close.
  - **All and Unstaged** (`DiffSource.listing`): a session's `__files__` has both lists, and `GitDiffSource` lists the disk
    against the base and against the index. The left side of Unstaged is what is staged, and its conversations have the
    page's `staged` anchors. `IndexWatch` (Java's `WatchService` on the git folder) relists when git writes the index or
    HEAD, so staging in a terminal moves a file out of Unstaged at once; the IDE's own watcher waits for the window's focus.
    On a Mac the IDE runs on the JetBrains Runtime, whose `WatchService` uses FSEvents; the JDK's own polls. Tried on
    Linux only.
  - **Settings** (`SettingsPanel`): at the right over the code, beside the tree, opened by the bar's gear, closed by Esc
    or a click outside. It lists the keys as the keymap has them now.
  - **Claude points at code:** the viewer follows the shown session's `__point__` (`DiffViewer.point`): the file opens,
    the lines are framed (`DiffPanes.frame`) until a click in the code, and the viewer's tab is chosen in its window. It
    writes `__here__` as the page does (`tellNow`), so `web_diff.here` reads the place in IntelliJ too.
- **Kept across restarts:** `ViewerMemory` (no IntelliJ import, JSON) in `ViewerStore` (`ide-review-diff-viewer.xml`):
  text size, line numbers, and per checkout the last file, the source, the view, the two hide switches, closed folders,
  viewed marks per source and view, drafts, closed conversations. A git file's version hashes its texts and its status *name*: an enum's own hash changes with
  every run.
- **Full screen** (`FullScreen`): the viewer's body moves into the IDE frame's `JLayeredPane` at
  `PALETTE_LAYER + 50`, over the tabs, tool windows, toolbar and status bar and under every popup (completion, go to
  definition's list); the frame enters the platform's own full screen with `IdeFrameEx.toggleFullScreen(true)` (on a
  Mac, the native full screen), only when it was not in it already. Nothing of the IDE is hidden or closed, so leaving
  shows exactly what was open. The bar shows when the mouse reaches the top edge (an `AWTEventListener` while it is on).
  Choosing another tab or opening a tool window leaves full screen. The macOS part cannot be tried on Linux: the calls
  are `WindowManager.getFrame`, `JRootPane.getLayeredPane`, `IdeFrameEx.isInFullScreen` and `toggleFullScreen`.
- **2026.3:** `UIUtil.applyRenderingHints(Graphics)` is gone in build 263; the parts use
  `GraphicsUtil.setupAntialiasing`. Compile against 263 too with `-PlocalIdePath=<an unpacked IU 2026.3>` before landing.

### The viewer harness

A second plugin, never shipped, in `src/harness` (its descriptor is `src/harness/resources/viewer-harness.xml`). It runs
a script in a real IDE of `harnessIdeVersion` (default 2026.3.2, a Gradle property) and writes screenshots and
`results.json` to a folder. The first-run dialogs are off by system properties in `build.gradle.kts`.

    xvfb-run -a -s "-screen 0 2560x1440x24" ./gradlew runViewerHarness \
        -Pireview.harness.project=<a git checkout> -Pireview.harness.script=<script> -Pireview.harness.out=<folder>

The project opens, and after the script's `exit` the IDE closes. The IDE saves documents typed into when it exits, so
use a throwaway checkout. One command a line, `#` starts a comment:

| Command | Does |
|---|---|
| `wait <ms>` | Waits; give the IDE about 8000 ms at the start to open the project |
| `window <w> <h>` | Opens a frame with `DiffPanes` and nothing else |
| `theme light\|dark` | Sets the IDE's Light or Dark theme and its editor scheme |
| `source head\|fork\|rev <rev>\|web` | `GitDiffSource` against HEAD, the fork point or a revision, or the newest `/web-diff` session of the project |
| `file <path> [first\|last\|top]` | Shows a file of the diff |
| `step 1\|-1` | Next or previous change |
| `imports open\|closed`, `numbers on\|off`, `font <size>` | What the bar will set |
| `scroll x\|y <px>`, `line left\|right <n>` | Scrolls |
| `insert <line> <text>` | Puts text at the start of a right-side line in a write command (`\n` is a new line) |
| `keys <line> <text>` | Types with real keystrokes at the start of a right-side line (`\|` is Enter) |
| `save` | Saves all documents |
| `under left\|right <line> <px>` | Puts a plain component of that height under a line |
| `tab <path> [keep]` | Opens the file in a normal tab and lists its folds, inlays and highlighters; closes it again unless `keep` |
| `shot <name>` | A PNG of the frame |
| `measure <name>` | The surface: the gap, the gutter's parts, scroll bars, the share of code |
| `aligned <name>` | Every visible row with both sides: are its lines at the same height? |
| `folds <name>` | The fold regions of each editor |
| `timing <name> <n>` | The UI-thread time of `n` typed lines |
| `close`, `leaks` | Disposes the panes, then counts editors left behind |
| `exit` | Writes `results.json` and closes the IDE |

The viewer's editor tab has its own commands (`ViewerHarness`). Linux has no Mac keymaps, so `bind` gives a keymap of
the harness's own the keys the owner's keymap has: NextDiff and PreviousDiff on meta alt DOWN and UP, HideAllWindows on shift meta F12, the font keys on meta EQUALS and MINUS, the viewer's Open on meta I and Files on meta 0.

| Command | Does |
|---|---|
| `ideframe <w> <h>` | Sizes the IDE window |
| `bind <action> <stroke>`, `keycheck <stroke>` | Adds a key to the harness keymap; lists the actions on a key |
| `key <stroke>` | A key with modifiers to the focus owner through the IDE's queue (`meta 0`, `shift meta F12`) |
| `viewer`, `attach`, `editors`, `vclose` | Opens the tab; takes the tab a key opened; counts editors now; closes the tab |
| `vsource <key>`, `vfile <path>`, `walk <n>` | Picks a source (`session:<sid>`, `git:fork`, `git:head`, `git:rev:<rev>`); shows a file; next change n times |
| `vclick left\|right <line>`, `type <text>`, `choose <n>`, `filebutton`, `boxtext <name>` | A line number's click; real keystrokes (`\|` Enter, `^` Shift+Enter, `~` Esc); an answer button; a file button; the focused box's text |
| `vbar <control>`, `vnumbers on\|off`, `caret <side> <line> <col>`, `action <id>`, `toolwindow <id> show\|hide` | What the bar and the IDE do |
| `append <path> <text>`, `sh <name> <command>`, `doc <name> <line>` | Another program saves a file; a shell command; the right document's state |
| `vstate`, `vmeasure`, `sources`, `tooltips`, `memory` | What the viewer shows, its surface, the source list, the bar's tooltips, what is kept |
| `dump <name>` | The viewer's components with bounds, visibility and label text |
| `vview all\|unstaged`, `vhide tests\|viewed`, `vtick <path>`, `vunmark <name>`, `vfont <n>` | The bar's view, a chip of the open tree, a tick in the tree, the settings' Unmark all viewed or Undo, the code's size |
| `vlisted <name>`, `vclickcode left\|right` | What the tree lists, the views, the frame, rows and columns visible; a press in the code |
| `doctiming <path> <n>` | `n` typed lines into a project file's document, with no viewer: the IDE's own cost |
| `registry <key> <value>` | Sets a registry value (an option's name for a multi-value key) and lays the editors out again |

`timing` also samples the UI thread and every thread in a read action while it types, into `profile <name>`.
`-Pireview.harness.internal=true` runs the IDE in internal mode with `idea.disposer.debug`, so slow operations on the UI
thread and disposables left behind are reported in `idea.log` (`.intellijPlatform/sandbox/*/log_runViewerHarness/`).
`vlisted` counts columns by a character's advance as the editor lays out the file's longest line, so fractional
advances count as they are drawn. `vfile ms` and `vnext ms` are lists of every timing; they include the harness's own polling and queue hops, 50 to 70 ms more than the viewer's own time.

Jobs that build on the panes add their own commands to `Harness.command`.

## Links from a reply to the Diff Viewer

A walkthrough in Claude Code is a list of short sentences, each one a link to the lines it speaks about (`skills/web_diff/SKILL.md`,
"Point at code"). `web_diff.point` takes such a link's address as it is and writes the session's `__point__`, which the
open page and the Diff Viewer both follow. What hands a click in the terminal to that command is still to build: Claude Code
opens only `http` and `https` addresses, so the link stays a web address.
