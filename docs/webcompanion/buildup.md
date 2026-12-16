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
- With `rest` in the spec, every other unplaced piece of class docs, translation, changelog, version, lock or generated goes there. So does an edit of only whitespace, except in files where indentation has meaning (Python, YAML, Makefile). A step then shows the text of one language, and the other languages are listed at the end.

Errors:

- A changed line in no step, or in two.
- An unknown piece, range or group. A stale `cut`.
- A tab with two files. A step that shows no file.
- A missing or repeated `why`. A quote that is not found. `inferred` without "probably".
- `same` with no member of the group in the step's `take`.
- "step 7" in a sentence when there is no step 7.
- A file with a tab and no entry in `places`.
- Over 5 tabs in a step. Over 25 lit lines in a tab. Over 30 words in `why` or in `then`. A label or a place over 8 words.

Warnings: over 12 steps, over 3 tabs, over 20 lit lines in a step, a tab that draws over 22 rows with its folds (a slide holds no more), over 22 words in `why` or `then`, more than half of the changed lines shown in a change of over 100 lines, a `why` that opens with "This adds", "Now we", "Then we", "Update" or "First I", and a lit line that uses a name a later step makes when `then` does not name it.

It prints errors, then warnings, then one line:

```
error   in no step: src/orders/LimitPolicy.java +36-40 (5 lines, piece 8)
error   step 6 A: src/orders/OrderService.java +18 is already in step 4
warning step 3: then has 25 words, better at most 22
11 steps. 290 changed lines in 10 files, each in one step: 130 shown, 138 folded, 22 at the end.
```

The check proves that no changed line is missing, doubled or invented. It does not prove that a cause is true or that the order explains the change.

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
| `look` | Unchanged lines, by their number in the final file, that stay visible. |
| `same` | Groups whose other members belong to this step. One member stands in this step's `take`. |
| `from` | Where the cause comes from, required: `code`, `inferred` (the sentence says "probably"), or `{"quote", "at"}` with `at` one of `message`, `request`, `base:<path>` or `head:<path>`. A quote is found across line breaks and comment marks. |
| `rest` | One sentence for the remainder. The command fills the list. |

A spec holds no code, no line text, no count and no label such as "change 2 of 3". The command derives all of them.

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
  "counts": {"shown": 130, "folded": 138, "same": 0, "rest": 22, "files": 10}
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

## The renderer

`webcompanion/shared/static/buildup.js` and `buildup.css` draw a built file in every place. `buildup.js` is a classic script with no dependency and no DOM access. It sets `globalThis.Buildup`, so a browser, a module and node all load it. Python reaches both files with `webcompanion.shared.read_static("buildup.js")`, and the daemon serves them beside any session's own files.

| Function | Returns |
|---|---|
| `Buildup.frames(built)` | The frames, each `{key, step, tab}`. The keys are `before`, `step:1`, `step:1b`, `step:2` and, when there is one, `rest`. |
| `Buildup.html(built, key, opts)` | The HTML of one frame. `opts.paint(lines, lang)` returns one HTML string for each line; without it the text is escaped. `opts.motion`: lines that come in grow in. `opts.lines`: `[a, b]`, rows with these numbers are pointed at. `opts.controls`: Back and Next in the foot. |
| `Buildup.endLine(built)` | "264 changed lines in 43 files, each in one step: 31 shown, 33 folded, 191 the same edit again, 9 at the end." |
| `Buildup.langOf(path)` | The highlight.js language name of a file. |
| `Buildup.keyOf(built, step, tab)` | The key of step 3, tab B (`step:3b`), or null. |

A frame shows the title with a dot for each step and "Step 3 of 6", the cause and its `then` line, the tabs A, B, C with the file's name, its place, "change 2 of 3 here" and its counts, the code, and on the last frame the end line. The first frame, `before`, shows the first file as it was, with nothing lit. `rest` lists the files at the end with their class and line count. `buildup.css` reads the stage's colour tokens (`--panel`, `--ink`, `--code-bg`, `--add-bg`, ...) and falls back to their light values.
