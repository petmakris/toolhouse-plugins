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
    `ComparisonManager` settles them off the UI thread.
  - The left editor keeps a vertical scroll bar of 0 px. With none at all its gutter stops following the scroll. Both
    viewports use `SIMPLE_SCROLL_MODE`, as `DiffUtil.disableBlitting` does.
  - APIs that are not plain public platform API: `DiffDrawUtil` (the diff colours; used by IntelliJ's own diff, no
    stable alternative) and `EditorEmbeddedComponentManager` (impl package, for components under a line).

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

Jobs that build on the panes add their own commands to `Harness.command`.
