---
name: web-diff
description: Open a diff as a full-window web page, both sides edge to edge in VS Code's dark colours, with full screen and comments on any line that reach this session. Use when the user wants to read or review a diff, a branch, a pull request's checkout or uncommitted work in the browser, asks for a side-by-side diff with more room, or types /web-diff. For VS Code's own window use show-diff; for IntelliJ use pr-diff.
---

# web-diff

One page for one diff: a file at a time, old on the left and new on the right with nothing between them. An added
file stands on the right alone, in green, and a deleted one on the left alone, in red. Every file is shown whole and no line is wrapped: a long one is read by moving both
sides sideways. Only the imports are folded, into one line that a click opens; their changes are not counted and not
stopped at, and a file where nothing else changed is dimmed and passed over. The page needs the webcompanion daemon (`/doctor` checks it).

The same diff opens in IntelliJ with the action Diff Viewer (⌘I), which shows the newest session of the checkout and its conversations.
It has the page's review features: Hide tests, Hide viewed, All and Unstaged, and its settings at the right. It moves to the lines
`web_diff.point` names and answers `web_diff.here`, as the page does.

## Open

From the checkout:

```bash
ide-review-run web_diff.push --base <rev> --title "<short name>"
```

- `--head` is the files on disk unless a revision is given; untracked files are included.
- `--base` is `HEAD` unless given, which shows uncommitted work. For a branch, pass the commit it forked from
  (`git merge-base origin/<main> HEAD`), or a pinned base ref when the checkout has one: the main branch itself would show
  its own newer commits as deletions.
- **A pull request:** `ide-review-run web_diff.push --pr <number or address>` from a checkout of its repository, instead of
  `--base` and `--head`. It shows the pull request as it is on GitHub, against the commit it forked from, and touches no
  file, branch or index. Comments still go to this session, never to GitHub.
- `--cwd <checkout>` names another checkout. Nothing is checked out, staged or written there.

It prints `sid`, `url` and the number of files. Give the user the url. Relay a `note` when there is one: it says that
comments do not wake this session. Do not summarise the diff.

## Keep it current

A page of the files on disk is live: `live.py` runs beside it and brings a saved file to the page about a second later,
whoever saved it. Do nothing after an edit. The page keeps its line, its cursor and its comments; a file whose content
changed is no longer marked as viewed, so it is back in the tree. The dot beside "Live" is hollow when the follower died (a restart of the computer) or
stopped after a week with no change: run the same command with `--sid <sid>`, which starts it again.

The page is read-only and shows the disk. With the switch "Editing" in its settings (⌘,) the user can also
edit the right side of a live page. So read a file again before changing it, and never write back an
older copy. The left side, a pull request, a deleted file and a file with CRLF line ends or no UTF-8 are read-only.

A page of the files on disk has two views, switched in its bar: **All** is everything since `--base`, **Unstaged** is only what
is not staged, against what is. Staging moves a file out of Unstaged by itself. So one page serves a branch whose reviewed part
is staged: never open a second page for the new changes.

A pull request or two commits do not follow by themselves: after a push, run the same command with `--sid <sid>`.

## Point at code

When the user asks to see code, or an explanation rests on certain lines, move their open page there in the same turn:

```bash
ide-review-run web_diff.point --sid <sid> Name.java:200-206
```

The page opens the file and frames those lines until the user clicks in the code; so does the IntelliJ Diff Viewer while it
shows this session, and its tab comes to the front of its window. One line is `Name.java:42`; `--left` is
the old side. A page address with a place stands for `--sid` and the place:
`ide-review-run web_diff.point 'https://<host>/s/<sid>/#Name.java:200-206'`. The command prints the lines it framed: check that they are the ones meant. Show one place at a time, say in
one or two sentences what it does, and go to the next when the user says so. 
Every place in code that a reply names is a link to the page's public address, never a bare line number:
`[ProposalGoal 69-75](https://<host>/s/<sid>/#ProposalGoal.java:69-75)`. Claude Code opens only web links: it drops a
click on any other scheme. A click opens a browser tab; with the Chrome extension of webcompanion (its `chrome` folder) the
tab that already shows this diff moves to the place in its stead.

**Walking someone through a change** is a numbered list in the order the code runs, grouped under a few short headings.
Every step is one short sentence, and that sentence is the link; the address itself is never written out, because a list
of long addresses cannot be read:

```markdown
**The administrator saves the settings**
1. [The request arrives and is checked](https://<host>/s/<sid>/#SettingsController.java:25-28)
2. [The rules are saved](https://<host>/s/<sid>/#SettingsService.java:25-30)
```

Read the line numbers from the files in the same turn. Tell the user to choose **All** when a step is outside Unstaged.

## See what the user points at

When the user speaks of "this" code, a line or a selection and names none, read it before answering, never ask for it:

```bash
ide-review-run web_diff.here --sid <sid>
```

It prints the file, the lines they selected or have framed, else the line of their cursor, and how long ago they moved there.
It reads the place in the page or in the IntelliJ Diff Viewer, whichever the reader moved in last.

## Answer a comment

A comment arrives as a message whose first line is `WEBCOMPANION_EVENT skill=web-diff sid=<sid> event_id=<id>`.

1. `webcompanion event --sid <sid> --event-id <id>` prints it. Its text names the file, line and side, quotes the line,
   and then holds the user's words.
2. Read the code around the line in the checkout. Answer a question in 2 to 4 sentences, the answer first. The page draws
   Markdown: lists, tables, links, and code in the theme's colours. Give every fence its language; `diff java` shows
   removed and added lines. A file of this diff in backticks (`Name`, `Name.java`, `Name.java:45`) is a button that opens it.
   When the answer ends in a question, end it with a `choices` fence, one short answer a line: each is a button that sends it. When the user asks for a change,
   make it, bring the page up to date, and say what changed.
3. Write the answer to a file with `Write`, then post it, which also marks the comment as answered:

```bash
webcompanion reply --sid <sid> --event-id <id> --text <file>
```

After this session was closed and resumed, `webcompanion watch --kind web-diff --sid <sid>` with `run_in_background: true`
prints the comments still waiting. When the user is done, `webcompanion end --sid <sid>`.

## The page

| Control | Does |
|---|---|
| File name, or ⌘0 | The files over the code, as a tree of modules and folders; a click on a folder closes it. Next file goes down the tree. On top, Hide tests and Hide viewed; the tick before a name marks that one file as viewed or takes the mark off |
| Sliders icon, or ⌘, | The settings, over the right side, beside the file tree when both are open: every switch with its key, the text size, the themes, the other keys. Esc closes it |
| Hide tests, ⇧⌘U | Test code leaves the tree, the counts and the keys: source sets such as `src/test`, and the usual names of other languages. A link still opens it |
| Hide viewed, ⇧⌘E | On from the start: a viewed file leaves the tree. Off shows them all with their tick. Unmark all viewed takes every mark off, and Undo puts them back until the settings close |
| ⇧⌘, ⇧⌘. | Previous, next file; a hidden or viewed file is passed over, also by the keys for changes |
| ⌘[ ⌘] | Previous, next change; past the last one, the next file |
| A click in the code, or ↑ ↓ | A cursor: arrows, ⌥ by word, ⌘← ⌘→ (or fn← fn→) to the ends of the line, ⌘↑ ⌘↓ to the ends of the file, ⇧ selects, ⌘A the whole side, ⌘C copies (the line when nothing is selected). Any arrow brings it, and the arrows alone never change the file or the change; Esc removes it |
| Line number | Comment on that line; Enter sends. The number again, ✕ or Esc closes the box: an unsent text is kept, a sent comment stays behind its highlighted number |
| Themes, line numbers | One theme, Black. Without line numbers a narrow strip stays beside each line, to comment on it |
| ⌘+ ⌘− | Bigger, smaller code; the bar and the panels keep their size |
| Live, or the pull request's number | What the right side is; the green dot says that saved files arrive by themselves |
| All, Unstaged | Every change, or only what is not staged, each with its number of files; without the hidden ones; the lines in view stay. Viewed marks are kept for each |
| Typing, on the right side of a live page | Edits the file: undo ⌘Z ⇧⌘Z, comment ⌘/, delete line ⌘⌫, Tab and ⇧Tab, cut and paste. ⌘S or Save writes it to the disk, unstaged; until then it is kept in the browser and marked ● |
| Keep mine, Take disk | Shown when the same lines changed on the disk meanwhile: the disk's version is on the left, the typed one on the right. Changes to other lines are joined without asking |
| ✓ | Marks the file as viewed and opens the next one to read |
| ⇧⌘L | Shows or hides the line numbers |
| ⌘W | Chrome closes the tab and no page can take the key, so Chrome asks first; Esc stays |
| F, or the corner icon | Full screen; the bar comes back at the top edge |
