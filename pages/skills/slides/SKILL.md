---
name: slides
description: Use when the user wants to build, extend, audit, review or export one of their single-file HTML presentation decks (a presentation whose subject is a user interface — what a screen, field or dialog shows and how to use it — goes to the spotlight skill instead) — "start a new deck for Thursday's talk", "add two slides to that deck", "does that slide overflow?", "open the deck so I can review it", "/deck <path>", "re-export the deck and its PNGs". Review happens on the deck itself: its steps panel (S, or the Steps button) lists every reveal step beside the slide, and Claude edits the .html from the user's comments. Decks live in one decks folder, set with `$SLIDES_DECKS_DIR` or `~/.config/slides/config.json`, and take their look from a theme the user can swap. Not for Confluence pages, artifacts or generic slide requests.
how: "Inlines the canonical 1280x720 harness from framework/ and the chosen theme as snapshots the deck owns, writes slides from the existing component vocabulary using the deck the decks folder names as its markup reference, then measures every element against its slide rect in a real browser. Exporting is a separate job that runs only when the user asks for it."
collections: [none]
argument-hint: "[create|extend|review|export] <deck folder, slug, date or topic>"
allowed-tools:
  - Bash
  - Read
  - Write
  - Edit
  - Grep
  - Glob
  - mcp__playwright-headless__browser_navigate
  - mcp__playwright-headless__browser_evaluate
  - mcp__playwright-headless__browser_take_screenshot
  - mcp__playwright-headless__browser_close
---

> **This writes into the decks folder, which is somebody's working tree.** Nothing is
> committed. Review with `git diff` and discard with `git checkout --` if it is wrong.

Decks are hand-written HTML: one 1280×720 canvas per slide, one shared harness, one theme. The
harness has one source of truth, [`framework/`](framework/) in this skill, and every deck carries
its own **snapshot** of it, with the **theme**, pasted in by `framework/inline.py` between marker
pairs. From then on the deck owns that copy: edit the deck's copy when that one deck needs a
change, edit `framework/` when future decks should get it, re-run `inline.py` on a deck only to
adopt the current framework. Everything else stays in the deck's own `.html`, out of a fixed
vocabulary of classes.

**One deck in the folder is the reference, and `$DECKS/README.md` names it.** Where decks
disagree, that one wins. That README also holds the rules the decks obey.

## First: is this an explanation of a user interface?

**A presentation about screens is a spotlight, not a deck.** When the subject is what a screen,
field, dialog, panel or flow shows and how people use it ("present what changed in Jira", "walk
the team through the new field", "a help page for this tab"), stop here and use the `spotlight`
skill in this plugin (`$(pages-run root)/skills/spotlight/SKILL.md`): the real screen with
a dashed ring and a small balloon on the part being explained, one part at a time. Never
put screenshots on 1280×720 slides with numbered badges and a legend.

A deck is for a talk that argues something: a proposal, numbers, a decision, a plan. When a
request is both, the screens become a spotlight and the deck links to it. If unsure which one
the user wants, build the spotlight and say so in one line.

## Before anything else

**Find the decks.** The decks folder is set once, by the user, and never guessed from the
current directory: `$SLIDES_DECKS_DIR`, else `$MB_DECKS_DIR` (the older name), else
`"decks_dir"` in `~/.config/slides/config.json`. The plugin's `decks_dir` setting (`/config`), when saved, is handed over as `$SLIDES_DECKS_DIR` unless that is already set. `bin/decks where` resolves it. Run this
block, with the rest of any step that uses `$SLIDES` or `$DECKS`, in one Bash call — the
Bash tool keeps no variables between calls:

```bash
SLIDES="$(pages-run root)/skills/slides" || exit 1
DECKS="$(python3 "$SLIDES/bin/decks" where | sed 's/  (.*//')"
```

**If no decks folder is set** (`decks where` exits 3), ask the user where their decks
should live, then set it up there:

```bash
python3 "$SLIDES/bin/decks" init <folder> --use
```

That creates the folder with a `README.md`, a starter `PRESENTATION-STYLE.md`, the
`export-pdf.py` exporter and a `.gitignore`, and records the folder in
`~/.config/slides/config.json`. **If the folder is set but has no `export-pdf.py`**, say so
and offer the same `init` on it — it only adds the files that are missing.

Then:

1. `ls "$DECKS"` — the folder list is the index.
2. **Read `$DECKS/PRESENTATION-STYLE.md`.** It is the house style — how long a slide may be,
   which words are refused, what belongs on a slide at all versus what is spoken over a live
   demo. It binds every slide you write here, and it is where the standing answer to "the
   slides are too long" lives. If `$DECKS/playbooks/<slug>/` matches the deck being written,
   read that too: the style file governs length, wording and density, the playbook governs
   structure and running order. Job 3 (review) loads the same files.
3. Read `$DECKS/README.md` and open the deck it names as the reference. The shared CSS/JS
   comes from `framework/` (below), so the reference deck's job is narrower than it
   used to be: it shows which **markup vocabulary** current decks use. If
   the README names no reference, ask the user which deck to copy from rather than guessing
   from date order.
4. Read [`references/components.md`](references/components.md) before writing any slide.
   It catalogues every reusable class, the markup shape each one expects, and which ones
   are shared versus deck-local.
   Its last section, *Visual components (framework 3.9.0)*, holds the shared building blocks
   (terminal windows, tab bar, copy-on-click commands, command and step cards, a skill board
   with legend, a stamp, diagram blocks, link cards): copy a slide from
   `templates/component-gallery.html` instead of drawing one of those again.
5. **Read [`references/recipes.md`](references/recipes.md) and name the recipe every slide follows.**
   A slide shows the thing, as a diagram or a real capture; it never lays out sentences in boxes
   (two callouts side by side is a document, not a slide). R1, *map and screen*, is the problem or
   change slide: the real systems with the real calls on their wires, and real screen crops under
   them with the difference ringed.

### Then: is there a playbook for this deck?

`components.md` says how a slide is drawn, not what it should say. Playbooks live with the decks, at `$DECKS/playbooks/<meeting-slug>/`, never in this skill. Run `ls "$DECKS"/playbooks/ 2>/dev/null`; if a folder matches the meeting, read its `PLAYBOOK.md` before writing content, else ask the user what the meeting expects. [`references/playbooks.md`](references/playbooks.md) says why they stay out of the skill.

Never invent a class that a component already covers, and never write a slide as free
inline CSS when `.introb`, `.flow`, `.ctxp`, `.grail`, `.stab` or `.card` would carry it.

---

# Job 1 — Create a deck

### The folder

```
YYYY.MM.DD-slug/
├── YYYY.MM.DD-slug.html   the deck — same name as the folder, this is the master
├── YYYY.MM.DD-slug.pdf    export (gitignored, regenerated)
├── png/                   one PNG per slide (gitignored, regenerated)
├── notes.md               the talk plan
├── assets/                editable originals of anything embedded
└── demo/                  artifacts shown live
```

Hard rules from the README:

- **The deck file is named after its folder**, so it stays self-identifying when shared alone.
- **Nothing else at the top level.** Not a mockup, not a draft, not a colour study — those
  go in `assets/` or are deleted when the deck ships. Git has the history.
- **Decks embed their own content.** Every image is embedded as a `data:` URI. `assets/`
  holds the editable original; the deck holds the embedded copy. The shared CSS/JS is
  embedded the same way, as the framework snapshot (see below).
- **Icons come from the shared icon library.** Find a ref with `icons find <words> --one-style`, write
  `<img src="icon:<ref>?size=64">`, and run `icons embed <deck>.html` once at the end (the `icons` skill).
- A folder ending in **`-working-draft`** is local-only, gitignored, and never published.
  Drop the suffix when the talk ships.
- `.pdf` and `png/` are gitignored and regenerated — never hand-edit either.

### The file

Copy [`references/skeleton.html`](references/skeleton.html), then run `python3 "$SLIDES/framework/inline.py" <deck>.html` once: the skeleton's framework, theme and logo marker pairs are empty on purpose, and that command fills them with the current `framework/deck.css` and `deck.js` and the configured theme. The skeleton also has one cover and one content slide
in the reference deck's markup vocabulary. Change the `<title>`, the cover, and the slides.
Then:

- **The framework blocks belong to this deck now.** A fix this deck needs goes into its
  own copy, between the markers; a fix every future deck needs goes into `framework/`.
  New components go in a **new `<style>` block** after the `<!-- /framework:css -->` marker.
- If a slide needs something the framework doesn't have, that's a per-deck override — add
  it to that new `<style>` block, never by editing `framework/` for a one-off.
- **Run the theme's adapt step.** If the theme's folder (`~/.config/slides/themes/<theme>/`)
  has an `adapt.py`, run `python3 <that folder>/adapt.py <deck>.html` after writing or changing
  slides and before the layout audit, and read that folder's `README.md`: a theme that copies a
  company template moves margins, rebuilds the cover and adds a footer, and the README's layout
  limits (where the title band ends, where the footer starts) bind the audit like overflow does.
- **A slide that shows a code change, a feature's code or a proposed solution is a build-up.** The code is
  rebuilt one piece at a time, and each piece comes after the sentence that says why it is needed. Write the
  build-up spec and build it with the webcompanion package (`webcompanion buildup pieces`, `check`, `build`; the
  spec's reference is `docs/buildup.md` of that package), so its steps add up to the real diff. Put the built file
  beside the deck, give the build-up a slide of its own with `<div class="buildup" data-spec="NAME.built.json"
  data-steps="1-4"></div>`, and run `bin/deck-buildup <deck>.html` after the theme's adapt step and after every
  change. Each frame becomes one reveal: one keypress shows the next step or the next file tab. The stage draws the
  same spec on the same board. See `.buildup` in `references/components.md` and recipe R2 in `references/recipes.md`.
- **One short quoted block of code is `pre.code`, coloured by `bin/deck-code <deck>.html`.** Write it as
  `<pre class="code" data-lang="java">…</pre>` in plain text and run the command after the theme's adapt step and
  after every change; never colour code by hand. `data-lit="2-3"` points at lines. See `.code` in `references/components.md`.
- **All code is dark.** Every `pre.code` and every `.termwin` draws on black in VS Code's Dark+ colours, the code theme
  of `@petmakris/code-theme` (vendored with its version in `annotate/static/code-theme/`, which every skill of the plugin that draws code reads). Short code inside a card is a `<code>`
  black chip; `<code data-lang="java">` gets its words coloured by `bin/deck-code` too. Code in a title stays plain
  monospace. A deck never paints its own code paper-coloured; `.termwin.light` is only for a window of prose.
- Per-deck content is exactly: the `<title>`, the cover slide, the content slides, the
  `.floatnav` links, and any extra `<style>` blocks.

### Before the user sees it: the audience pass

Every deck, new or changed, passes [`references/audience-pass.md`](references/audience-pass.md) before
the user sees it: each topic opens with who asked, what its unknown names are, the problem and what was
built; every term is introduced before it is used; and a fresh agent that reads only `bin/deck-text`'s
output retells each slide correctly. A deck that fails it is not finished, however it looks.

### Framework, harness, themes, notes.md

Read [`references/framework-and-themes.md`](references/framework-and-themes.md) when a deck needs a change to the shared framework, a new or swapped theme, a question about what the harness does (zoom, page numbers, present mode, progressive reveal, jump nav), or a `notes.md`. What always holds: colours and faces come from the theme's tokens, never literal values; give every jumpable slide an `id`; there are no speaker notes in a deck.

---

# Job 2 — Extend a deck

Adding slides to a deck someone already presented from.

1. **Read the whole deck first.** Which components it already uses is the constraint —
   a new slide should be recognisable as belonging to the same deck.
2. **Insert `<section class="slide">` in place.** Nothing has to be renumbered: the
   harness rewrites `.pg` and `.num` on load. If the deck has a `.home-toc` or a
   `.floatnav`, add the section link there too, and give the slide the matching `id`.
3. **Prefer an existing component.** If the new slide needs something genuinely new,
   add a new `<style>` block; do not grow the shared one.
4. **Run the theme's adapt step**, if the theme has one (Job 1), then
   **run the layout audit** (below) on the whole deck, not only the new slides — a slide
   added between two others can push nothing, but a component copied from another deck
   often lands with the wrong `top`.
5. **Update `notes.md`** — the running order table and its timings are now wrong.

Components copied from another deck can collide with what is there (`.st` is both a `.ctxp` subtitle and the tree status pill in older decks; use `.stt` for the subtitle). `references/components.md` flags the rest.

---

# Job 3 — Review a deck

"Open the deck", "let me review these slides", `/deck <path>`: give the user **the deck's own link**, one link
per deck (30 December 2026: "why so many different things?"). The deck carries its **steps panel** (framework
3.13.0): S, or the `☰ Steps` button, presents the deck in the window with every press listed beside the slide, slide
by slide, each reveal named by its heading with its caption; a click jumps there, and the address holds the step
(`#slide-5-step-3`), so a link opens on one step with the panel open. Take the comments the user gives per step. Never a
canvas, never a sheet of PNG frames, never a second page. **Read [`references/review.md`](references/review.md) and follow it.**
A deck on an older framework is refreshed with `framework/inline.py` first; `bin/deck-steps` (a separate step-through
page) stays only for a deck that cannot be refreshed.

**Editing text in place.** When the user wants to change a deck's words themselves ("let me edit the
captions"), run `bin/deck-edit open DECK.html` and give the address it prints: the same deck with its steps panel
open and the panel's **Edit text** switch on, served by webcompanion (the switch exists only there), where every text of the slides changes on a double-click (a title, a
caption, a table cell, a label in a diagram's box; not source code, words drawn in an SVG, or words that share an element
with a picture: put those in a `<span>` of their own); Enter saves, Escape puts the old words back. Each save wakes this
session with a `WEBCOMPANION_EVENT` (kind `deck`): run `bin/deck-edit apply DECK.html`, which writes every saved
edit into `<deck folder>/edits.json` (key to html) and into the deck, then rebuild a generated deck, run the theme's adapt step and the layout check, and `webcompanion ack` the
event. The user's words are theirs: never reword them, only report a layout problem they cause.
`open` gives every text its `data-edit` key. **A generated deck runs `bin/deck-edit mark DECK.html` right after its build**,
before the theme's adapt step: it sets the same keys on every build and writes the words of `edits.json` back, and names
the edits whose source words have changed since. The address holds the step on screen (`#slide-5-step-3`), in the editor as in
the panel, so a refresh stays there and a link can point at one step. `open` refuses a deck older than framework 3.13.0. `bin/deck-edit keys DECK.html` lists the keys: `<slide id>.title`,
`<slide id>.say.<step>`, `<slide id>.txt.<hash>` for the rest.

**Captions and narration.** A deck can carry, for each step, the words said there: a caption, `class="say say0"`
for the slide as it opens and `class="say frag" data-frag="k"` for step `k`, its words in a `<span data-edit="<slide id>.say.<k>">`
(`references/components.md`, "Captions"). The captions show as a subtitle in present mode only. They are one source for
three readers: `bin/deck-text` prints each step's caption ("Says:"), the steps panel lists it beside
the step, and `talk:talk` narrates the deck from it ("Narrating a deck" in its SKILL.md: the stage steps through the deck
while the voice reads each caption). All three read the deck through `reader.py`, which counts steps as `framework/deck.js`
does; `pages-run slides.reader DECK.html [--from N] [--json]` prints what a narration says, and `--steps` every step with its
caption, what it adds and what it removes. A slide with no caption is read from its title and what each step adds, so a deck
without captions still narrates; write captions where the words matter.

**Moving a deck from outside: the step API (framework 3.10.0).** A page that frames a deck (a narration on a talk stage, the
old step-through page) moves it with messages, never with fake key events: `{type:'deck:go', slide, step}`
puts it in present mode at that slide (from 1) and step (0 is the slide as it opens), `{type:'deck:info'}` answers with
every slide's step total and captions, and the deck sends its parent `deck:ready` once loaded and `deck:at {slide, step,
total}` on every change. The same calls are `window.Deck.go/info/at` for a script of the same page. A deck whose framework
snapshot is older has no API: refresh it with `framework/inline.py`.

---

# Layout discipline

**This is the step that costs time when it is skipped.** Slides are absolutely positioned
children of a fixed 720px-tall `overflow:hidden` canvas. Nothing warns you: content that
runs past the bottom is silently clipped, and content that stops 300px short just looks
wrong to everyone in the room. Neither shows up in the HTML.

So measure, in a browser, before exporting.

```bash
cd "$DECKS/<deck-folder>" && python3 -m http.server ${user_config.slides_audit_port} >/dev/null 2>&1 &
echo $! > "${TMPDIR:-/tmp}/slides-audit.pid"
# … audit …
kill "$(cat "${TMPDIR:-/tmp}/slides-audit.pid")"
```

Stop the server by its PID, never with `pkill -f`: on macOS a pattern match also kills any process
whose command line happens to hold the same words.

Then load `http://localhost:${user_config.slides_audit_port}/<deck>.html` (the port is the plugin's `slides_audit_port` setting; if it reads as a placeholder, use 8777) and run
[`references/layout-audit.js`](references/layout-audit.js) against it — paste it as the
`function` argument of a Playwright `browser_evaluate` call, or wrap it in `( … )()` in
DevTools. It sets `.deck` zoom to 1 (the harness fits the deck to the window, which
would skew every measurement), then for each slide reports:

- **`overflow`** — every descendant whose rect escapes the slide rect, and by how much on
  each side. `.num` is excluded on purpose: the gutter marker is pinned at `left:-46px`
  *outside* the canvas by design, and counting it would flag every slide in every deck.
- **`gaps`** — vertical dead bands over 60px between the slide's direct children, and
  between the lowest child and the floor.

**Then look at every slide you changed.** The audit measures; it does not see a label sitting on a
wire or a crop showing the wrong part. In the scrolling view a `.frag` is hidden until scrolled to, so
before a screenshot inject `.frag,.frag *{opacity:1!important;visibility:visible!important;transform:none!important}`
and take an element screenshot of `#<slide id>` (`browser_take_screenshot` with `target`), then read
the PNG. For a review with the user, the deck's steps panel (Job 3) shows every reveal step instead.

Stop the server when you are done.

**Any overflow is a bug.** A healthy deck reports `overflow: []` on every slide. Never fix one by shrinking type below the component's own scale; split the slide. A gap is a question, not a verdict: read [`references/reading-the-audit.md`](references/reading-the-audit.md) to decide.

---

# Job 4 — Export

**Run this only when the user asks for it.** The `.html` is the master and it is what
gets presented from; a `.pdf` and a `png/` folder exist only for handing the deck to
someone as a file. Editing a deck does not oblige you to re-export it, and a stale
`.pdf` beside an edited `.html` is not a defect worth reporting — it is a file nobody
asked for yet. Export when a PDF is actually needed, and not before.

```bash
python3 "$DECKS/export-pdf.py"            # every deck
python3 "$DECKS/export-pdf.py" 2026.08    # only folders whose name contains this
```

Needs Chrome or Chromium, and poppler for the PNG step: `brew install poppler`. No network is needed: the framework and theme are inlined in each deck.

The script bakes a print stylesheet into the `.html` (regenerated, never hand-edited, always last before `</head>`), prints to PDF via headless Chrome at 1280×720 per page, and renders one PNG per page at 192dpi into `png/`. [`references/export-print-block.md`](references/export-print-block.md) says why the print block forces Helvetica and undoes the zoom; read it when a PDF looks wrong.

### Decks stay local

**This skill does not publish.** It does not post decks to Confluence, does not upload
them anywhere, and does not put them in front of an audience. A deck's whole life here
is the folder it lives in: write it, measure it in a browser, and export it to PDF when
someone asks for a PDF. If a deck needs to reach other people, that is a decision the
user makes and carries out themselves — do not offer it, do not prepare for it, and do
not treat an unpublished deck as unfinished work.

## Other tools a deck uses

- **`spotlight`** (this plugin): a talk about a screen is a spotlight, not a deck; a deck links to it.
- **`stage`** (the talk plugin): `stage show` with a deck file keeps the deck in front of the user
  while you edit it, reloading on every save; use it when they want to watch the slide change.
- **`icons`**: an icon on a slide is a ref from `icons find <words> --one-style`, embedded once at the
  end with `icons embed <deck>.html`.
- **`dataviz`**: read it before putting a chart on a slide.
- **A capture tool's frames** (an app's screenshots, a report of real runs): the real screens recipe R1
  in [`references/recipes.md`](references/recipes.md) crops from them. Never draw a mock-up of a screen
  that can be captured.

## Output

Say what changed, and list every path touched:

**Files written:**
- `<path>` (created | modified)

Then name the recipe each new or rebuilt slide follows, then the audit result in one line per slide that had a finding, and the export line if
you ran one. If you did not run the layout audit, say so — do not imply a deck was
checked when it was not.
