# Build-up: the spec, the command and the renderer

A build-up explains a change of code by rebuilding it one small piece at a time. Each step gives a cause, then the code that answers it. One JSON spec holds the order of the pieces and the sentences. It holds no code. `webcompanion buildup` cuts the real diff into numbered pieces, checks the spec against it, and writes the built file that every place draws: the stage board of the talk plugin, a slide of a deck, or markdown.

The command uses the standard library and git, and runs on Python 3.9 and later.

## The command

| Command | What it does |
|---|---|
| `webcompanion buildup pieces BASE..HEAD [--repo DIR] [--full]` | Cuts a git range into numbered pieces. |
| `webcompanion buildup pieces --proposed DIR [--base REV or DIR] [--gone PATH ...] [--repo DIR] [--full]` | The same for a proposal: finished files in a folder. |
| `webcompanion buildup check SPEC` | Proves the spec. |
| `webcompanion buildup build SPEC [-o FILE]` | Checks, then writes `<name>.built.json`. |
| `webcompanion buildup text SPEC [--step N]` | Checks, then prints markdown. |
| `webcompanion buildup verify SPEC --cmd 'CMD'` | Builds the files after each step in a temporary clone and runs CMD there, up to the first step that fails (`docs/adopt.md`). |

Exit 0: no errors. Exit 1: the spec has errors. Exit 2: the file is not JSON, an argument is wrong, or git failed.

### `pieces`

It prints, in this order:

1. The `source` object to paste into the spec, with the full commits and the `cut`.
2. Each file's pieces: number, class, new and old lines, and the line that says most. With `--full` it prints the code with its line numbers.
3. One line for each group of the same edit: `G1: household → group; pieces 3 5 9; 32 files, 187 lines`.
4. One line for each new name: `LimitPolicy: made in 4, used in 6`. A name is a match of words, so it is a hint.

How a diff is cut:

- `git diff -U0` with renames found. Neighbouring hunks join when at most 3 unchanged lines stand between them, under the same function heading, and at most 24 changed lines together.
- A run of more than 8 lines is cut after a blank line where the next line returns to the run's own indent. A part still over 24 lines is cut again one indent deeper.
- A removed part joins the added part it shares 30% of its words with. Otherwise it is a piece of its own.
- A moved, binary or mode-only file is one piece with no lines. It must be placed too.
- Numbers run from 1 in diff order.

Classes: code, test, config, migration, translation, docs, changelog, version, lock, generated. A translation is a text file under a folder such as `locales/` or `i18n/`; a file under `docs/` is a document. A class decides only what may go to `rest`.

### `check`

Every changed line of the diff is a key: file, side and number. `take`, `fold`, `same` and `rest` give each key an owner. A key with two owners, or with none, is an error.

The command places some lines itself:

- Blank lines and imports fold into the first step that shows their file. When no step shows it, they go to `rest`.
- With `rest` in the spec, every other unplaced piece of class test, docs, translation, changelog, version, lock or generated goes there. A build file's line that only declares a test dependency is class test. A build-up explains how the feature works, so its steps show no tests unless the spec takes them. So does an edit of only whitespace, except in files where indentation has meaning (Python, YAML, Makefile). A step then shows the text of one language, and the other languages are listed at the end.

Errors:

- A changed line in no step, or in two.
- An unknown piece, range or group. A stale `cut`.
- A tab with two files. A step that shows no file.
- A missing or repeated `why`. A quote that is not found. `inferred` without "probably".
- `same` with no member of the group in the step's `take`.
- "step 7" in a sentence when there is no step 7.
- A file with a tab and no entry in `places`.
- A step's `name` over 40 characters.
- Over 5 tabs in a step. Over 25 lit lines in a tab. Over 30 words in `why` or in `then`. A label or a place over 8 words.
- A `look` note over 6 words. A `look` line that is no unchanged line of the tab's file.
- A `was` entry whose file the change touches, whose lines are no range of the file at base, whose `at` is not `base`, or whose `say` has over 8 words. A step with `was` whose `from` is not a quote at `base:<path>`.

Warnings: a step with no `name`, an editor section over 1,500,000 bytes (it names the largest file), over 12 steps, over 3 tabs, over 20 lit lines in a step, a tab that draws over 22 rows with its folds (a slide holds no more), over 22 words in `why` or `then`, more than half of the changed lines shown in a change of over 100 lines, a `why` that opens with "This adds", "Now we", "Then we", "Update" or "First I", a lit line that uses a name a later step makes when `then` does not name it, and a step that edits or removes lines with neither `look` nor `was`.

It prints errors, then warnings, then one line:

```
error   in no step: src/orders/LimitPolicy.java +36-40 (5 lines, piece 8)
error   step 6 A: src/orders/OrderService.java +18 is already in step 4
warning step 3: then has 25 words, better at most 22
11 steps. 290 changed lines in 10 files, each in one step: 130 shown, 138 folded, 22 at the end.
```

The check proves that no changed line is missing, doubled or invented. It does not prove that a cause is true or that the order explains the change.

### The files after each step

`buildup.replay(plan)` gives the bytes of every changed file after each step, for `webcompanion adopt` and `verify`. Unlike the editor section, it covers every file, and it moves imports and blank lines to the step that needs them. `docs/adopt.md` lists its rules.

## The spec

```json
{
  "buildup": 1,
  "title": "Orders: a daily limit for each client",
  "source": {"repo": "/work/shop", "base": "<full commit>", "head": "<full commit>", "cut": "50d94f41"},
  "places": {
    "src/orders/OrderService.java": "orders · the service that places orders",
    "src/orders/LimitPolicy.java": "orders · decides if a client may order"
  },
  "steps": [
    {
      "why": "An order above the client's daily limit must be refused before it is saved.",
      "then": "One call goes in at the place where every order is saved.",
      "from": {"quote": "Refuse orders above the client's daily limit", "at": "message"},
      "show": [{"take": ["3"]}]
    },
    {
      "name": "Where the limit comes from",
      "why": "The service has nothing called `limits` yet.",
      "then": "It is given a `LimitPolicy`, which knows each client's limit.",
      "from": "code",
      "show": [
        {"take": ["1", "2"]},
        {"take": ["5:+3-4", "5:+9"], "fold": {"5:+10-14": "compare today's orders with the limit"}}
      ],
      "same": ["G1"]
    }
  ],
  "rest": "Also in this change: the changelog and the version."
}
```

| Field | Meaning |
|---|---|
| `source.repo` | The repository, relative to the spec file or absolute. It never reaches a built file. |
| `source.base`, `head` | Full commit ids, never a branch name. |
| `source.cut` | The digest that `pieces` prints. A moved branch or a new way of cutting changes it, and the check stops. |
| `places` | One text for each file that has a tab: the area and what the file is for, at most 8 words. |
| A reference | `13` is a whole piece. `13:+76-77` is the new lines 76 to 77 of piece 13. `13:-62` is its old line 62. |
| `show` | One entry is one tab, and one tab is one file. The order is A, B, C. |
| `take` | The lines that come in or leave at this step. They are lit. |
| `fold` | Lines that belong to this step and stay hidden, each with a label of at most 8 words. |
| `look` | Unchanged lines, by their number in the final file, that stay visible and are lit on the board. An item is `"120-124"`, `120`, or `{"lines": "120-124", "note": "read by every order"}`; the note has at most 6 words. |
| `was` | Optional, on a step. Old code from a file the change does not touch: `[{"file", "at": "base", "lines": "1-8", "say"}]`. `lines` is a range of the file at base, at most 25 lines; `say` has at most 8 words. The step's `from` is then a quote at `base:<path>`. |
| `same` | Groups whose other members belong to this step. One member stands in this step's `take`. |
| `name` | Optional. What the step does, at most 40 characters, such as "Where the limit comes from". The editor's bar shows it beside the step numbers; without it the bar says "Step 2". |
| `from` | Where the cause comes from, required: `code`, `inferred` (the sentence says "probably"), or `{"quote", "at"}` with `at` one of `message`, `request`, `base:<path>` or `head:<path>`. A quote is found across line breaks and comment marks. |
| `rest` | One sentence for the remainder. The command fills the list. |

A spec holds no code, no line text, no count and no label such as "change 2 of 3". The command derives all of them.

### The old code a step replaces

A step that replaces a mechanism shows the old one first, then the new code. Three things carry it:

- **Was rows.** The lines a step's moves take out stay on the board, dimmed, struck and marked "was", above the lines that replace them, until the reader leaves the step. The spec says nothing for them: the board derives them from the step's moves. Imports and blank lines leave without a trace. A run of more than 6 lines shows its first 5 and "… 4 more lines".
- **`look` with a note.** Unchanged lines of a tab, such as the line the old mechanism guards, are lit when the step's reason opens, with the note in a chip beside the first line.
- **`was`.** Old code in a file the change does not touch, such as the place the old switches are defined, comes in as a reference tab marked "old code": the file at base, the range lit with `say` beside it, the rest folded. The tab stands only while its step is on screen.

When a step's reason opens, the view stands on its reference tab, else on its first lit line.

In this invented change, the Ledger flags (a dict read by a string name, in `src/flags.py`) are replaced by an Acme enum. `src/flags.py` stays as it is, so step 1 shows it with `was`. Step 2 rewrites the check in `place`; the board keeps the old check as a was row, and `look` lights the call the check guards.

```json
"steps": [
  {
    "name": "The Acme enum",
    "why": "The Ledger flags are a dict read by a string name, so a typo turns a switch off.",
    "then": "Each switch becomes a member of `AcmeFeature`.",
    "from": {"quote": "return LEDGER_FLAGS.get(name, False)", "at": "base:src/flags.py"},
    "was": [{"file": "src/flags.py", "at": "base", "lines": "1-8", "say": "the Ledger flags, read by name"}],
    "show": [{"take": ["1"]}]
  },
  {
    "name": "Orders read the enum",
    "why": "`place` still asks the Ledger flags for `daily_limit` by its name.",
    "then": "The service is given its features and checks `AcmeFeature.DAILY_LIMIT`.",
    "from": "code",
    "show": [{"take": ["3"], "look": [{"lines": "11", "note": "the check the switch guards"}]}]
  }
]
```

The check warns when a step edits or removes lines and has neither `look` nor `was`: the reader then sees the replacement without what it replaces.

### A proposal

For code that is not written yet, the finished files go into a folder, such as `proposal/v1/`, with the paths they have in the project. Only files that change are there, whole. The source is `{"proposed": "v1", "base": ..., "cut": ...}`, where `base` is a commit of `repo`, a folder beside the spec, or `null` when every file is new, and `gone` lists files the proposal removes. Every place writes "Proposed, not in the repository." above a proposal.

## The built file

`build` refuses a spec with errors, so a built file is always a checked one. It needs no repository to be shown.

```json
{
  "buildup": 1, "title": "…", "proposed": false, "source": {"base": "…", "head": "…"},
  "before": [[" ", 18, "    public Order place(Order order) {", null]],
  "steps": [{
    "why": "…", "then": "…", "from": "code",
    "files": [{"path": "src/orders/OrderService.java", "place": "orders · …", "nth": 1, "of": 3, "new": false,
               "lines": [["~", null, "… 17 unchanged lines", null], ["+", 20, "        limits.check(order);", null]]}],
    "same": [{"change": "household → group", "files": [{"path": "…", "lines": 4}]}]
  }],
  "rest": {"say": "…", "files": [{"path": "CHANGELOG.md", "class": "changelog", "lines": 3}]},
  "counts": {"shown": 130, "folded": 138, "same": 0, "rest": 22, "files": 10},
  "editor": {
    "files": [{"path": "src/orders/OrderService.java", "place": "orders · …", "new": false, "gone": false, "before": ["line", "line"]}],
    "steps": [{"name": "The call", "moves": [{"file": 0, "at": 20, "take": 0, "put": ["        limits.check(order);"]}]}],
    "rest": [{"file": 0, "at": 3, "take": 1, "put": ["line"]}],
    "names": [{"name": "LimitPolicy", "step": 2}]
  }
}
```

A row is `[kind, number, text, note]`:

| Kind | Row |
|---|---|
| `" "` | Unchanged context. A line that a later step deletes is also context until it leaves. |
| `+` | Comes in at this step. |
| `-` | Leaves at this step, with its old number. |
| `=` | Came in at an earlier step. `note` is that step. |
| `~` | A fold. `text` is its label. |

Numbers are those of the final file, or of the old file for a deleted line, so they match the editor. Every jump in the numbers has a fold row. `before` is the first tab as it stood before the change, or null when that file is new.

### The editor section

`editor` holds the whole files and the moves that rebuild the change in them. The rows above stay for the slides and the text.

| Key | Meaning |
|---|---|
| `files` | Each file that a step shows, in the order the steps first show it: its path, its place, `new`, `gone` (the change removes it) and `before`, its lines as they were (empty for a new file). A file that only `rest` or a `same` group touches is not here. A file of a step's `was` comes after the others with `ref` true, its base text as `before`, the first `say` as its place, and no move. |
| `steps` | One entry for each step: its `name` when the spec gives one, and its `moves`. `look`, when the step has one: `[{file, lines, note}]`, the lines by their number in the new file, `note` only when the spec gives one. `was`, when the step has one: `[{file, lines: [a, b], say}]`. |
| A move | `{file, at, take, put}`: in file `file` as it is now, at line `at` (from 1), take away `take` lines and put the lines `put` there. An insert has `take` 0, a deletion an empty `put`, an edit both. Inside a step the moves follow the step's tabs, then the lines of each file from the top. |
| `rest` | The moves of the lines that no step shows. |
| `names` | A name that a step makes and another step uses: the name and the step that makes it. |

The files after step k are `before` with the moves of steps 1 to k applied in order. After the last step and `rest`, each file equals the new file, line for line. A fold has no effect here: every line of a step comes in. Over 1,500,000 bytes as JSON, `build` leaves `editor` out, and a place draws the rows. A built file without `editor`, as every built file before 1.18.0, is drawn as before.

## The renderer

`webcompanion/shared/static/buildup.js` and `buildup.css` draw a built file in every place. `buildup.js` is a classic script with no dependency and no DOM access. It sets `globalThis.Buildup`, so a browser, a module and node all load it. Python reaches both files with `webcompanion.shared.read_static("buildup.js")`, and the daemon serves them beside any session's own files.

| Function | Returns |
|---|---|
| `Buildup.frames(built)` | The frames, each `{key, step, tab}`. The keys are `before`, `step:1`, `step:1b`, `step:2` and, when there is one, `rest`. |
| `Buildup.html(built, key, opts)` | The HTML of one frame. `opts.paint(lines, lang)` returns one HTML string for each line; without it the text is escaped. `opts.motion`: lines that come in grow in. `opts.lines`: `[a, b]`, rows with these numbers are pointed at. `opts.controls`: Back and Next in the foot. |
| `Buildup.endLine(built)` | "264 changed lines in 43 files, each in one step: 31 shown, 33 folded, 191 the same edit again, 9 at the end." |
| `Buildup.langOf(path)` | The highlight.js language name of a file. |
| `Buildup.keyOf(built, step, tab)` | The key of step 3, tab B (`step:3b`), or null. |

A frame shows the title with a dot for each step and "Step 3 of 6", the cause and its `then` line, the tabs A, B, C with the file's name, its place, "change 2 of 3 here" and its counts, the code, and on the last frame the end line. The first frame, `before`, shows the first file as it was, with nothing lit. `rest` lists the files at the end with their class and line count. `buildup.css` reads the stage's colour tokens (`--panel`, `--ink`, `--add-bg`, ...) and falls back to their light values. The code and the tab of its file are black in both themes, in the colours of `@petmakris/backdrop`'s code theme: a page loads `vendor/backdrop-code.css` (the package carries it) before `buildup.css` and `buildup-editor.css`.

## The editor

`webcompanion/shared/static/buildup-editor.js` and `buildup-editor.css` play the `editor` section: the whole file as it was, and the change typed into it step by step. `buildup-editor.js` is a classic script with no dependency; it sets `globalThis.BuildupEditor`, and only `mount` touches the page.

```js
const ed = BuildupEditor.mount(box, built, {
  paint: (lines, lang) => [...html],   // one HTML string a line, as for buildup.js; without it the text is escaped
  words: (key, vars) => "text",        // every word the editor shows; BuildupEditor.words() is the English table
  reduced: () => false,                // true: no motion
  on: (event) => {},                   // {step, steps, phase, say} on every change of phase
  end: element,                        // stands at the right end of the tab row
});
```

`mount` returns null for a built file without `editor`. The box gets three rows: the tabs (41 px), the code, and the bar (90 px).

| Part | What it shows |
|---|---|
| Tabs | A tab for each file the story has touched, with its place and its count of new lines, or "removed". |
| Old code | The step on screen keeps the lines its moves take out as "was" rows, its `look` lines lit with their note, and its reference tabs. These rows have no number; row numbers, the minimap, the travel to a move and `texts()` count only the file's lines. |
| Code | 20 px a line. Only the rows in view and 40 on each side are in the page. Lines of the step on screen are green with a +, lines of earlier steps have a soft tint and "step 1" in the margin. A name used before the step that makes it has a red wavy underline, "not defined yet: step 2"; when that step ends it turns into a short green underline and goes. |
| Minimap | 76 px at the right edge: the whole file, the changed lines in colour, the view. A press goes there. |
| Reason card | A dark card over the last lines of the code, 18 px above the bar, at most 560 px wide: "Step 2 of 5 · the file", `why`, `then`, and the hint to continue. The code under it does not move. |
| Bar | The step numbers, the step's name and the one-line reason; then ‹, the main button, ›, ↺, what comes next, and the speed (1×, ½× or Instant). A press on the one-line reason opens the card again; Escape closes it. After the last step it shows the end line. The box's `--bue-room` length keeps the bar's right end free. |

A step plays so: the reason waits on the card; after Continue the view travels to each move's place, the place pulses, and the lines come in one by one. An edit inside a line is typed between its common start and end. A deletion is tinted red for 400 ms, then its gap closes. A scroll, the minimap or a tab during the typing pauses it. ½× doubles every time.

| Call | Does |
|---|---|
| `ed.do(action, n)` | `main`, `next`, `back`, `replay`, `step` (with n), `pause`: the same as a press. False when it does nothing in this phase. |
| `ed.show(step, [a, b], path)` | The board with `step` in, lines a to b of the file lit. |
| `ed.word(step, at, len)` | Lights the word at that place in the reason's text (`why`, a space, `then`). |
| `ed.keys({space, arrows})` | Whether the editor takes Space and ← → itself. Both are on at first. Keys in a field with text, and Space on a focused button, are left alone. |
| `ed.texts()` | Each file's lines as the editor holds them, for checks; never a was row or a fold. |
| `ed.state()`, `ed.destroy()` | The phase, the step and the file on screen; and the end of all motion and listeners. |
| `BuildupEditor.after(editor, k)` | The files after step k; past the last step also `rest`. Node runs it too. |
| `BuildupEditor.scene(editor, k, upto)` | What step k shows beside its code after its first `upto` moves (all when null): for each file its was runs `{at, texts}`, its lit lines `{at, note}` by their place at that point, and a reference file's `range` and `say`. Node runs it too. |
| `BuildupEditor.reduce(state, action, n)` | The controller, below. |

The controller has one phase at a time. A press, a key and a call of `do` all go through `reduce`; no phase moves on by itself except `code`, which ends in `done`.

| Phase | On screen | The main button | `main` leads to |
|---|---|---|---|
| `before` | The files as they were | Play step 1 | `reason` of step 1 |
| `reason` | The reason card | Continue | `code` |
| `code` | Lines come in | Pause | `paused` |
| `held` | "Every move" waits | The next move, such as "Add 22 lines" | `code`, which plays that move |
| `paused` | The code as far as it came | Resume | `code`, back at the place |
| `done` | The step is in | Play step 3, or Play again | the next `reason`, or step 1's |

`next` puts the rest of the step in at once and opens the next reason. `back` takes the step on screen out. `replay` plays the step again from its reason. `step` plays from that step.
