# Adopt: a source branch taken in step by step

`webcompanion adopt` brings the change of a source branch into your own branch one step at a time. Each step lands in the working tree as unstaged changes. You read it, edit it, stage what you accept and commit when you like. The next step is merged onto your version of the files.

The source branch stays as it is. The command reads git and writes working files only. It never runs `git add`, `git rm`, `git commit` or `git update-index`, and it never writes a ref or HEAD. Staging is how you accept a change.

The command uses the standard library and git, and runs on Python 3.9 and later.

## The commands

| Command | What it does |
|---|---|
| `adopt start SOURCE [--spec S \| --commits] [--as NAME] [--base REV] [--json]` | Replays SOURCE step by step and opens the flow on your branch. |
| `adopt next [K \| A-B] [--restore PATH ...]` | Merges the next step, step K, or steps A to B as one merge, into the working tree. |
| `adopt show [K]` | Prints step K's change as a diff, the next step when K is not given. |
| `adopt status [--json]` | Lists the steps, which are in, which are declined, the next one and the open conflicts. |
| `adopt left [--stat] [--step K]` | Lists what the source has that your working tree lacks, by step. |
| `adopt undo` | Takes back the last step, when you have not edited or staged its files since. |
| `adopt decline K [PATH]` | Leaves out step K, or only its file PATH. |
| `adopt stop` | Ends the flow. Your branch and its files stay as they are. |

`-C DIR` before the command names the repository; without it the current folder is used.

Exit codes:

| Code | Meaning |
|---|---|
| 0 | Done. |
| 1 | `next` left conflict markers, or the spec has errors. |
| 2 | A wrong argument, or git failed. |
| 3 | Refused: the repository or the flow does not allow the command now. The message says why. |

### `start`

With `--spec S`, the steps are those of a build-up spec of the source's change (`docs/buildup.md`). The spec must pass `webcompanion buildup check`. Its `base` is the base and its `head` is the tip. When the source branch has moved past the spec's `head`, `start` warns and the flow follows the spec.

Without a spec, or with `--commits`, each commit of the source on its first parents is one step. Its name is the commit's subject. The base is the merge-base of the source and `origin/HEAD`, `origin/main`, `origin/master`, `main` or `master`, the first that exists, or `--base REV`.

Your branch is named like the source without `-ai-`: `feature-ai-limits` gives `feature-limits`, and `ai/limits` gives `limits`. `--as NAME` gives another name.

`start` makes no branch, because a branch is a ref. You must be on your branch, at the base, before `start` opens the flow. When you are not, it refuses with exit 3 and prints the line that makes the branch:

```
adopt: the adopting branch must be feature-acme at the base 3f2a91c0d1, and the working tree is on main. Make it with: git switch -c feature-acme 3f2a91c0d1e2...
```

With `--json` it also prints, on stdout, the object a wrapper reads:

```json
{"refused": "the adopting branch must be ...", "name": "feature-acme", "base": "<full commit>",
 "command": ["git", "switch", "-c", "feature-acme", "<full commit>"]}
```

`start` also refuses while git has a merge, rebase, cherry-pick or revert open, when a tracked file has changes, and when a flow is open on the branch.

When the files after the last step still differ from the tip, `start` adds one more step, "the rest": the tests, documents and other files that no step of the spec shows.

### `next`

`next` merges one file at a time. For a step k, the base B is the file after step k-1, theirs T is the file after step k, and ours O is your working file. A range A-B merges with the file after step A-1 as base and the file after step B as theirs.

| Case | What `next` does | Result |
|---|---|---|
| O equals T | Nothing. | `already` |
| O equals B | Writes T. | `applied` |
| Both changed | `git merge-file -p -L yours -L "step k-1" -L "step k: NAME" O B T`. | `merged`, or `conflict` with markers |
| A new file, absent in your tree | Creates it. | `new` |
| A new file you made too | Merges with an empty base. | `merged` or `conflict` |
| The step deletes the file, O equals B | Deletes it. | `deleted` |
| The step deletes the file, you changed it | Keeps yours. | `delete-modified` |
| You deleted the file | Leaves it deleted. `next --restore PATH` writes T. | `you-deleted`, or `restored` |
| A rename | Merges your file at the old path, or at the new path when you moved it already, into the new path, and deletes the old path when it was unchanged. | the merge's result at the new path, `moved` at the old |
| A binary file, O equals B | Writes T. | `applied` |
| A binary file both changed | Keeps yours. | `binary` |

`next` prints the step's name, its why and then, each file with its result and the lines that changed in it, and the imports it added in one line. With conflicts it exits 1.

`next` refuses while git has a merge or rebase open, while a file still holds the conflict markers of an earlier step, for a step that is in already, and for a declined step. A range cannot hold a declined step.

### `undo`

`undo` takes back the last step only. For each of its files it checks that the file still has the bytes that `next` wrote and that the index holds the same blob as when `next` ran. Then it writes your earlier file back, or removes a file the step created. When a file was edited or staged since, it refuses and names the file.

### `left`

`left` compares each file of the source with your working file, line by line, and gives each hunk the steps its lines belong to. A line that the source adds belongs to the step that brings it in; a line that the source removes belongs to the step that takes it out. A hunk of only your own lines is not listed, nor a hunk whose steps are all declined. `--stat` prints the counts of each file, `--step K` the hunks of step K only.

The steps of the lines come from matching the files after each step with `difflib`, so a line repeated many times in one file can be given the wrong step.

## The replay

`start` computes the bytes of every changed file after every step, and keeps them as snapshots. For a spec, `buildup.replay(plan)` does it:

- Every changed line comes in, or leaves, at the step that the spec places it in. A line of a `same` group is at its own step, not at the next step that shows its file.
- An import that the build-up folded with its file, or that a `same` group placed, comes in at the first step whose real lines in that file use a name it brings: `LimitPolicy` of `from shop.limits import LimitPolicy`, `C` of `import a.b.C;`. It never comes before the step that declares that name. A removed import leaves with the last step whose removed lines use its name. An import whose names no changed line uses comes with the file's first step.
- A run of blank lines comes with the nearest changed line, the one below when both are as near.
- A `package` line comes with the file's first step.
- A renamed file takes its new path at the first step that touches it. A new file appears at its first step; a deleted file goes at the step that removes its last line.
- A binary file, or one that is not UTF-8, changes whole at its first step.
- After the rest, every file must equal the tip byte for byte. Otherwise `replay` raises `Stop` and `start` refuses.

For commits, `buildup.replay_commits(repo, base, tip)` takes the files of each commit.

## Every step compiles

`webcompanion buildup verify SPEC --cmd 'CMD'` clones the spec's repository into a temporary folder, checks out the base, and writes the files after step 1, step 2 and so on. After each step it runs CMD with the shell, in the clone's root. It stops at the first step whose CMD exits other than 0, and prints that step's output:

```
step 1 passes (The mode)
step 2 fails (A post checks by mode): exit 1
  src/ledger.py: Mode is used and not imported
Steps that pass before it: 1.
```

It exits 0 when every step passes and 1 when one fails. It reports; it changes no spec.

## The state

The state of a flow is outside the repository, in one folder for each branch:

```
${XDG_STATE_HOME:-~/.local/state}/adopt/<sha1 of the absolute git common dir>/<branch, URL-quoted>/
  state.json      the flow
  replay/<sha256> every file's bytes after each step, your files before each step, by their sha256
  events.jsonl    one line for each event
  current.json    the step last brought in, for the editor and the call board
```

`stop` sets `stopped` in `state.json`, removes `current.json` and `replay/`, and keeps `events.jsonl`.

### `state.json`

```json
{
 "v": 1, "repo": "/work/ledger", "branch": "feature-acme", "source": "feature-ai-acme",
 "source_commit": "<full commit>", "tip": "<full commit>", "base": "<full commit>",
 "mode": "spec", "spec": "/work/acme.json", "started": "2026-12-17T18:02:11+0100", "stopped": false,
 "steps": [{"name": "The mode", "why": "A ledger needs a mode.", "then": ""}],
 "paths": {"src/ledger.py": ["<sha256 after step 0>", "<after step 1>", null]},
 "moved": {"src/names_b.py": "src/names_a.py"},
 "applied": [{"from": 1, "to": 1, "at": "...", "files": [
   {"path": "src/mode.py", "result": "new", "ours": null, "written": "<sha256>", "index": null,
    "base": null, "theirs": "<sha256>", "conflicts": 0, "ranges": [{"at": 1, "lines": 6, "removed": 0}]}]}],
 "declined": [{"step": 4, "path": "logo.bin"}],
 "conflicts": [{"step": 2, "path": "src/ledger.py", "kind": "conflict", "count": 1,
                "base": "<sha256>", "ours": "<sha256>", "theirs": "<sha256>"}]
}
```

| Key | Meaning |
|---|---|
| `steps` | Every step, the rest last when there is one. Step k is `steps[k-1]`. |
| `paths` | For each path, the sha256 of its bytes after step 0 (the base) to the last step, or null where the file is not. A sha256 names a file in `replay/`. |
| `moved` | A renamed file's new path and its old one. |
| `applied` | The merges in the order they ran. `from` and `to` are equal except for a range. |
| A file record | `result` as in the table of `next`. `ours`: the sha256 of your file before the merge, kept for `undo`. `written`: the sha256 of the file after. `index`: the blob the index held, read with `git ls-files -s`. `base` and `theirs`: the merge's inputs. `ranges`: where the file changed, as below. `from`: a rename's old path. |
| `declined` | `path` null declines the whole step. |
| `conflicts` | The files whose conflict markers are still there. |

A range `{"at": 12, "lines": 3, "removed": 1}` says that lines 12 to 14 of the file after the merge are new, and that they replaced one line of your file. `lines` 0 marks a removal before line `at`.

### `events.jsonl`

Every line is one object with `v`, `at`, `event` and `branch`, and the fields of its event:

| Event | Fields |
|---|---|
| `flow.started` | `source`, `source_commit`, `tip`, `base`, `mode`, `steps`, `state` (the path of `state.json`) |
| `step.applied` | `from`, `step`, `name`, `files`: each `{path, result, ranges}` |
| `conflict` | `step`, `path`, `kind` (`conflict` or `binary`), `count`, and `base`, `ours`, `theirs`: the paths of the three snapshot files |
| `resolved` | `step`, `path`: the file's markers are gone. Any command of the flow notices it. |
| `step.undone` | `from`, `step`, `files`: the paths |
| `step.declined` | `step`, `path` (null for the whole step) |
| `flow.stopped` | `applied`: the steps that were in |

### `current.json`

```json
{
 "v": 1, "repo": "/work/ledger", "branch": "feature-acme", "source": "feature-ai-acme",
 "state": "/home/.../state.json", "steps": 5, "from": 2, "step": 2,
 "name": "The ledger keeps a mode", "why": "The ledger is made with a mode.", "then": "",
 "files": [{"path": "src/ledger.py", "result": "conflict", "ranges": [{"at": 5, "lines": 5, "removed": 2}],
            "conflict": "conflict", "open": true,
            "base": "/home/.../replay/<sha256>", "ours": "/home/.../replay/<sha256>",
            "theirs": "/home/.../replay/<sha256>"}],
 "next": 3, "updated": "2026-12-17T18:05:40+0100"
}
```

`step` is the last step brought in, 0 before the first. `conflict` is `conflict`, `binary` or null; for a conflict the three snapshot paths open a three-way merge, since the command writes no unmerged index entries. `open` is false once the file's markers are gone. `next` is the step that `next` brings, or null.
