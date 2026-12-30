# pages

A Claude Code plugin that puts Claude's work in front of you in a browser. Claude writes you a long answer. You read it on a page, click the one paragraph you disagree with, and type why. Claude rewrites that block and leaves the rest as it is.

![A four-part plan; the reader comments on one part, submits the round, and only that part is replaced while the rest of the page holds still](docs/img/hero.webp)

| Skill | What it does |
|---|---|
| `annotate` | A long answer in a browser; comment on one part, only that part is rewritten |
| `slides` | Build, audit and review HTML decks |
| `spotlight` | Explain a screen part by part, a balloon on each |
| `canvas` | Many screenshots on one canvas, with comments pinned on them |
| `dataflow` | A feature's path through the code; hover a field to light its route |
| `specimen` | One Java object filled with real values, nulls marked |
| `journey` | Pin comments on an app's screens and send them as one batch |
| `draw` | A drawing pad at a fixed link; Update sends the sketch to your session |
| `annotate-doctor` | Check this machine can run everything, and install the daemon |

## Requirements

- **`uv` on your `PATH`** (`brew install uv`, or `curl -LsSf https://astral.sh/uv/install.sh | sh`).
  Every skill that talks to the webcompanion daemon runs under `uv`, which
  fetches the `webcompanion` package on first use and caches it. Python 3.9 or
  newer, which `uv` finds or fetches.
- **`python3` on your `PATH`, version 3.9 or newer,** for the helpers that do
  not touch the daemon (slides, spotlight). They use the standard library only;
  there is nothing to `pip install`.
- **`bash` and `curl`** (both ship with macOS and every mainstream Linux).
- **`/canvas` only:** building a canvas makes thumbnails with Pillow, which
  `webcompanion-canvas build …` needs (it is a dependency of the `webcompanion` package).
- **macOS or Linux.** Windows is not supported.
- **`node`** — runs the ELK layout engine behind the flowchart layout
  switcher. Without it, `kind: "flowchart"` blocks still render, but fall
  back to the simpler grid layout and ship no layout control.

On a fresh Mac without the Xcode Command Line Tools there is no `python3` at
all; `xcode-select --install` or `brew install python` provides one. If
anything misbehaves after installing, run `/annotate-doctor` (the pages plugin) for a check of your machine.

## Install

    /plugin marketplace add petmakris/toolhouse-plugins
    /plugin install pages@toolhouse

A skill is invoked as `pages:<skill>`; the short form (`/annotate`) works while no other plugin has a skill of that name. `/config` holds the plugin's settings.

The skills push to the **webcompanion daemon**, an always-on service of its own: `uv tool install webcompanion && webcompanion install-service`.

## Use

Ask for something long — a migration plan, a critique of a design, a list of
findings, then push it into the view:

    /annotate

Your browser opens. Every part is commentable. Select a few words and press `c`,
or click a part, and type what should change. Comments collect into a round;
Submit round sends them together. Claude replaces only the parts you commented
on, the rest of the page does not move or reload, and a bar says how many parts
changed and which ones you asked for.

That first `/annotate` also arms the session: from then on every substantive
answer goes to the browser instead of the terminal, until you say "respond in
terminal". Nothing routes there on its own before you ask.

When Claude reaches a real fork it asks with a **decisions** part: one
recommended option, the others behind *See other ways*. Pick one, change your
mind, and the pick travels with the round.

![A decisions part: the reader opens the other options, picks one, changes their mind, and submits the round](docs/img/ca-02.webp)

## Decks

`/slides review <path to a deck .html>` gives you the deck's own link. Press S
(or the Steps button) and the deck shows every press in a panel beside the slide,
slide by slide, each reveal named by its heading. Click a step to jump there, or
walk them with Back, Next and the arrow keys; tell Claude what to change at which
step. To change words yourself, Claude opens the same deck with Edit text on.

    /slides review ~/decks/2026-quarterly-review

A folder resolves to the `.html` inside it with the same name.

The same skill builds and extends these decks, and its layout audit measures every
slide in a real browser. When a point runs off a slide, the audit names the
element and by how many pixels; the slide is split, never shrunk, and the audit
runs clean.

![The layout audit lists an overflow of 46 pixels on slide 2; after the split every slide reports no overflow](docs/img/ca-10.webp)

## Not just prose

Claude splits each answer into parts and picks a kind per part — a decision
becomes clickable options, a protocol becomes a sequence diagram, a UI idea
becomes a working mock, a list of work becomes a jobs list with what is done,
running and blocked. Every kind is
commentable, and Claude rewrites the one you flag.

![One page of made-up parts: facts, an explanation, a before-and-after comparison, a map, a sequence, a flowchart, a decision, a jobs list and a table](docs/img/ca-03.webp)

### Sequence diagrams

Rendered by the plugin's own SVG layout engine — actors, phases, notes, and
three arrow types. Comment on the diagram and Claude redraws the flow.

![Sequence diagram part](docs/img/block-sequence.png)

### Flowcharts

Structured nodes with roles that drive shape and color — entry, decision,
success, error — plus `Class:line` references that jump to the source. Claude
can also emit the flow as restricted Python (`spec.source`), so you get a
*line* to comment on when you want the logic changed.

![Flowchart part](docs/img/block-flowchart.png)

### Interactive mockups

Real HTML with working `<style>` and `<script>`, sandboxed in an iframe — the
toggles toggle. Tag regions with `data-annotate-id` and comments can target
the sidebar or one settings row instead of the whole mock.

![A settings mockup: the toggles and buttons work, a comment on one row comes back as a rewritten row](docs/img/ca-04.webp)

### The reading machinery around them

- **Rounds** — comments batch into one explicit submit, so Claude wakes once
  per review pass, not once per thought.
- **Three verdicts per part** — comment, *delete*, or
  *compact* (fold its point into what stays). A whole review, not just margin
  notes.
- **What changed** — a rewritten part carries a *what changed* chip that
  shows the diff against the text you commented on.
- **Voice dictation** — dictate comments straight into the comment box
  (works on `localhost`, where the browser grants a secure context).
- **Fuzzy search** — filter a long answer down to the blocks that mention
  the thing you're looking for.
- **Paste images** — screenshots paste into comments and travel to Claude
  with the round.
- **Persistent workspaces** — documents live in the webcompanion daemon's
  storage until you delete them; close the tab, come back next month, the
  comment history is still there. The daemon's landing page lists your
  sessions, `/annotate resume <slug>` reattaches Claude to one, and
  `webcompanion forget --sid <sid or slug>` deletes one for good. Workspaces
  are stored centrally, at `~/.claude/webcompanion/workspaces/<kind>/<sid>/`
  (`annotate/` for this skill, beside `deck/`, `dataflow/` and the rest),
  never inside the project they were created from — so deleting a throwaway
  git worktree doesn't take its annotations with it. Nothing expires by
  default; a session left idle for 12 hours is only marked finished. The
  daemon reads no environment variables: `"retention_days": N` in
  `~/.claude/webcompanion/config.json` opts into N-day auto-expiry, and
  `"workspace_root": "/abs/path"` keeps workspaces somewhere else.
  `webcompanion migrate` moves workspaces left under the retired per-skill
  servers' roots into the daemon's.

## Spotlight

`/spotlight` explains a user interface part by part, as one self-contained
HTML page with no tooling to install. The real screen fills the page; each part
gets a dashed ring and a small balloon, placed where it hides the least of the
screen. Arrow keys walk the parts, and a narrow window lists the balloons under
the screen. The same spec is a board on `/stage` and in a `/talk` call.

![An orders screen; each part is ringed in turn with a balloon beside it, then the page stacks in a narrow window](docs/img/ca-07.webp)

## Canvas

`/canvas` shows a set of screenshots — every screen of an app, desktop and
phone, every state of a UI — as one canvas that pans and zooms. *Fit all* shows
everything; *Changed only* keeps the boards that changed since last time.
Comments pin on the shots and reach Claude through the daemon.

![Twenty shop screens on one canvas: pan, zoom, Fit all, then Changed only keeps the three changed boards](docs/img/ca-08.webp)

## Structure

`/dataflow` maps one feature's path through a codebase. In the field view,
hover a field and its route lights across every record while the rest dims.
The class view, where every node opens in the editor, needs a live session and
is not recorded.

![Hovering totalCents lights the three amounts it sums across Order, OrderDto and the JSON](docs/img/ca-12.webp)

`/specimen` shows one Java object filled with real values, with every null
marked in red. Ask about a field and the question reaches the session.

![An Order tree with chosen and captured tags and red null badges; a question on a null field is sent](docs/img/ca-11.webp)

## Sketches and journeys

`/journey <canvas>` attaches a session to an app's journey canvas. Pin comments
on its screens, press Send, and one batch waits for the session.

![Three comments pinned on three screens of a checkout, then Send; the batch waits for a session](docs/img/ca-15.webp)

`/draw` gives one drawing pad at a link that never changes, for sketching on a
tablet while you talk to a session. Each Update sends the drawing to it.

![A sign-in wireframe drawn by hand, Update pressed, and the event arriving in the session](docs/img/ca-16.webp)

## How it works

There is no per-response server. Every push renders the response as
addressable items and PATCHes them onto the **webcompanion daemon** — a
separately-installed, always-on service
([webcompanion](https://pypi.org/project/webcompanion/)). Your comment becomes an event on that
daemon; `webcompanion watch` wakes Claude, Claude rewrites the block and
PATCHes it back, and the page picks up the change over its SSE connection.
Sessions persist in the daemon's own storage, so you can close the tab and
come back to a document with its comment history intact.

The daemon's address and write token live in `~/.claude/webcompanion/config.json`.
Run `/annotate-doctor` to check whether the daemon is installed and running,
or to have it install and start it for you.

Voice dictation needs a secure browser context, so it works on `localhost` and
not over a LAN hostname.

## License

MIT
