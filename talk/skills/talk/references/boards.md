# Board details: map, sequence, compare, flowchart, screen, build-up, depth, world, code, and moving attention

The core guide (`SKILL.md`) says which board to pick and shows one example each. This file holds every field and every rule of how a board draws. The full spec fields are in `$SKILL_DIR/../../docs/block-kinds/sequence.md` and `flowchart.md`, and `webcompanion draw guide` prints the map spec.

## Paths and files

- A relative path is read inside `--code`.
- A `code` or `change` board also takes an absolute or `~` path to a file in any git work tree, such as another checkout or a branch cloned into the scratchpad.
- Its change is read in that file's own repository, and the board names it `<repo folder>/<path>`.
- A file git ignores, a path through `.git` and a hidden folder of the home folder (`~/.ssh`, `~/.config`) are refused, since the stage is served to other machines.
- A `page` file still has to be inside `--code`.
- `code` shows at most 60 lines you read in this turn. `highlight 44-47` before the bar marks lines. The line range is optional: a bare path (`[[show code: talk/live_turns.py | How a turn waits]]`) is accepted.
- `at <rev>` on a `code` board, after the line range and before `highlight`, reads the file as a commit, branch or tag holds it (`git show <rev>:<path>`), also a file deleted since: `[[show code: ledger/flags.py:1-20 at main~3 | The Ledger flags]]`. The board's header says `at main~3` beside its title. Every refusal above holds at any revision, by today's ignore rules, and a revision that starts with `-` or is a range (`A..B`) is refused.
- `change` is read from git: the file against HEAD, or against another revision with `since <rev>` (`talk/talk.py since HEAD~2`). One revision is diffed against the working tree, so it shows a branch's change only while the clone sits at that branch's head. `since A..B` compares two commits and never reads the working tree (`ledger/post.py since base..main`). A new file shows as all added, a file the range deletes as all removed.

## Map

- An architecture map is the map spec of `webcompanion draw guide`: `columns`, `boxes` on a grid, `zones`, `arrows`, each part's build step `b` and route step `r`, and `"layer": "route"` arrows with a badge `n`. A name, an arrow label or a column title is at most 60 characters and a line of a box 120: a longer one is refused by name.
- Give it a title that states the claim.
- Draw each process as a zone with its name and port, around the boxes it serves. A named part gets its own box, never only a column header.
- A forbidden relation is an arrow with `"tone": "red", "dash": true` and the label `never`. Draw only relations you speak about.
- With no verbs, each box or zone arrives with the first sentence that names it (its `name`, a zone's `label`).
- Parts no sentence names fill the sentences that name nothing, in build order (`b`). A box inside another rides in with it unless its own `b` is later.
- When the answer follows a request, the route's arrows arrive a step at a time, each with the sentences that name it (its arrow's `label`, or the step's caption title in `captions.route`).
- The box a route step arrives at is said with it, and the parts the request has not reached yet are faint.
- An answer that never names a route step leaves the route alone.
- Verbs: `[[next]]`, `[[all]]`, `[[+ box ask]]`, `[[+ zone 0]]` (a zone by its place in `zones`, from 0), `[[+ route 2]]` and `[[+ ask->svc]]` (a structure arrow by its two boxes).
- Points: `[[point: box ask]]`, `[[point: zone 0]]`, `[[point: route 2]]`. `route N` is the route arrow's step `r`, or its badge `n` when it has no `r`, so with only `n` set `route 3` is the arrow badged 3. A map has no `edge a->b` point (that is a flowchart's): point at the box the arrow ends in, or at its `route N`. A map point of any other form is refused with a `board:` line naming these three.
- The reader can tap any part shown for Ask about this and Play from here.

## Sequence

- A sequence is drawn as lanes: whole from the start, the steps not said yet faint, the step being said on an accent band.
- Each actor is a box over its lifeline in its `tone`: `blue` the AI or model path, `red` the central mechanism, `green` a rule that holds, `amber` a cost or a warning. An actor with no tone is plain, since a colour carries a meaning.
- Order the actors by who talks to whom, so an arrow crosses no unrelated lifeline, with the sender at the left end of a step. An author's guess at the order draws crossing arrows with labels sitting on other lifelines.
- Under its name go its `role` (what it is) and its `sub` (its file or service, such as `talk.py`).
- A call carries its `label` and its `sub` in a chip on its arrow. A reply's words sit bare over its dashed arrow.
- `checks` on a step (`[{"label": "scopes", "ok": true}, {"label": "already paid", "ok": false}]`) are tick and cross badges under its arrow.
- A phase is a band behind its steps, `{"id", "label", "start_at": <step id>}` in step order. When you say "two stages" or "phases" aloud, give the sequence `phases`, one for each stage, or the board draws no split. `n` numbers the walkthrough (several arrows may share one).
- An `outcome` (`{"tone", "title", "lines"}`) is a box that closes the diagram once the last step is shown. `[[point: outcome]]` lights it.
- `reply_to` on an `event` names the `request` it answers, and it must go back the way the call came. The call then holds a bar open on its receiver until the reply, with calls made inside it nesting their bars. This is how a wait is drawn.
- `groups` puts boxes round runs of steps: `{"id", "kind": "alt" | "par", "branches": [conditions]}` or `{"id", "kind": "loop" | "opt", "label": condition}`. A step joins one with `"group"` (and `"branch": 0, 1, ...` in an `alt` or `par`; a branch written `else` or `otherwise` reads as else).
- `ref` on a step (`talk/talk.py:2213`, relative to `--code`) gives its popup the source lines round that line.
- A box's steps follow one another and stay inside one phase.
- The reader can click any step for its popup (the call, those source lines, the step it answers, and Play from here), click an actor's card to follow it, and fold a box or a phase.
- A step's `arrow` is `request`, `event` (dashed), `self` or `band` (a sentence laid across actors).
- `sub` is a monospace line under the label, for a version or a path. `note` is a short right-hand value such as a date.
- Write every `label` as a short phrase that reads on its own, 3 to 8 words, with the sender as its implied subject ("turns the recording into words").
- On a phone a sequence of five actors or more draws each actor as a coloured letter (its first letter, else its words' initials; only the steps are numbered), with the names once in a key above the lifelines and the actors of the step being said named under the letters, so name an actor in a few words and do not count on its `role` or `sub` being shown there. Once the answer is over the board returns to its top.
- Each actor's chip is as wide as the space between two columns and wraps its `label`. On a phone a board of many actors puts every other chip on a second line, so keep actor labels to two or three words.
- With no verbs, each step comes in with the first sentence that names it (more than half the words of its `label`, or its id), each arrow arriving with its second end.
- A sentence that names nothing, such as an introduction, brings nothing. A `[[point ...]]` brings in what it lights.
- Parts no sentence names fill the sentences that name nothing, in order, and a `board:` line counts them.

## Before and after (a sequence with compare)

- Write one sequence whose spec holds `compare` instead of `actors` and `steps`: `{"title": "...", "legend": [...], "compare": {"before": {"label": "master", "actors": [...], "steps": [...]}, "after": {"label": "with the PR", "actors": [...], "steps": [...]}}}`.
- Each side is a sequence of its own, with the same fields and checks, so every step is a real call. Its `label` names it over its diagram. `title` and `legend` sit beside `compare`.
- `phases`, `groups` and `captions` are not supported with it. An `outcome` (`{"tone", "title", "lines"}`) is one verdict drawn once across both sides under the last row, faint until the last step is shown, lit by `[[point: outcome]]`, by the sentence that says the last step and at rest. Close a before/after answer by pointing at it (`amber` for a warning).
- The stage draws the two flows side by side, the before on the left and the after on the right, lined up row by row.
- A step in both flows sits level with itself. A side with no step in a row shows a plain box that says "No step here".
- A gutter marks each row: `=` the same, `~` changed, `+` new, `-` removed, an up-down arrow for moved.
- The stage pairs steps by id, else by the same `label` and `arrow`. Give a step the same id on both sides when it is the same step.
- A pair is the same row when only a replaced actor tells them apart, changed when its words differ too (the words that changed are bold, red on the left and green on the right), and moved when it runs between other actors that are on both sides or stands out of order.
- An actor on one side only is red and "removed" on the left or green and "new" on the right.
- `[[point: before]]` or `[[point: after]]` dims the other side. On a phone, where one side shows at a time, it switches the side. `[[point: both]]` brings both back.
- `[[point: step b2]]` lights that row on both sides. The before row of a moved step is `step was~b2`.
- Tell the before story first and the after story second: a sentence that names the words a step had before brings its row too.
- A malformed `compare` (a side missing, a side with fewer than two actors, a step naming an unknown actor) is not shown, and a `board:` line quotes why. `[[point: before]]` on a board with no `compare` is a `board:` line too.

## Flowchart

- A flowchart node's `role` is `entry`, `code`, `call`, `decision`, `success` or `error`.
- An edge may set `"line": "dashed"` and `"heads": "both"` or `"none"`.
- On the stage a flowchart is a map: the whole of it shows from the start as faint dashed ghosts, and each part lights up as you reach it.
- The part being said is drawn large with its `ref` or `method` and its `sub` under its label.
- Give every node a short `label` (2 to 4 words), its file or call in `ref` or `method`, and one line on what it does in `sub`.
- A map reads left to right, or top to bottom on a narrow board. A long name wraps inside its card.
- Loops still read in one direction: every way back runs under the map, or up a lane on the right when it reads top to bottom. An arrow from a part to itself is a small loop over that part.
- With no verbs, each node comes in with the first sentence that names it, as on a sequence.
- A node no sentence names comes in, not lit, with the last sentence said about the board, and a `board:` line names it. Say each node's label in the sentence about it instead.
- Every arrow's `label` (`yes`, `no`) is drawn on its arrow, faint until the arrow comes in.

## Bars

- A bars board answers how much, how long or how many: one row a thing, a bar as long as its value, a chip with the value and unit.
- The spec is `{"title", "unit", "scale": "linear" | "log", "bars": [{"id", "label", "value", "note"?, "tone"?}], "threshold"?: {"value", "label"}}`.
- `unit` is written once, for the whole board. A bar that names another unit is refused, since bars on one scale share one unit. The chip says `1 day`, `2 days`: write the plural, the board drops the s for a value of one. A board whose words are Greek writes its numbers with a comma (`2,5`), and `"decimal": ","` or `"."` says it for any other language.
- `scale` `log` draws ticks at powers of ten and a visible "log scale" badge. It refuses a value of zero or less. A linear board refuses a negative value.
- `value` is a number, never text with a unit in it. A zero is an empty bar on a linear board.
- `note` is a second line under the label: the place for a number you say ("about four cycles").
- Each bar's `label` is words you will say, and different from the others' (`L1 cache`, `L2 cache`, never `cache` twice).
- A `threshold` is one optional dashed line. There are no series and no markers.
- A label is at most 48 characters and a note 90 and no wider than the canvas (about 80 characters): each is one line. At most 24 bars. Cut it to the ones that carry the argument.
- Each bar arrives with the sentence that names it. Points: `[[point: bar ram]]`, `[[point: rows 2-3]]`. The rest view shows every row.
- A name that is nearly an id is read as it, with a `board:` line. One that is not names the ids the board has.

## Graph

- A graph board shows a commit graph or a tree, and what a change does to it. It is not a flowchart: use that for a process.
- The spec is `{"title", "lanes"?, "nodes": [{"id", "label", "lane", "state"?, "sub"?}], "edges": [{"from", "to"}]}`. An edge runs from the older node to the newer one.
- A `lane` is the row a node sits in (a branch name, or a level of a tree). Lanes run top to bottom in the order they first appear, or in `lanes`. A node's column is how many parents deep it is.
- Leave `lane` out of every node and the rows are made for you, one per leaf, as a tree is drawn.
- A tree that does not change (a B-tree index, a folder tree, a class hierarchy) is a graph with every node `same` and no `lane`: no before and after, no steps beyond naming each node as you say it. Use no lanes, and no diagram at all when the answer has no shape to draw.
- `state` is `same` (default), `new` (in the after only), `ghost` (there before, and after faint and dashed: still there, but nothing reaches it) or `struck` (there before, struck through after: removed).
- A node a change replaces or removes is `ghost` or `struck`: a node left `same` stays in the after as it was, so the old and the new would both show as current.
- With every node `same` the board is one graph. With any other state it is a before and an after, one above the other, and `[[point: before]]`, `[[point: after]]` and `[[point: both]]` point at a frame.
- On a phone one frame shows at a time, with a switch, and the node being said stays in view.
- Give a ghost its own lane to keep it clear of the copy that replaces it. Nodes that share a column and a lane stack in it.
- A duplicate id, an edge to a node that is not there, and a cycle are refused, and a `board:` line names the id.
- Points: `[[point: node d2]]`. A name that is nearly an id is read as it, with a `board:` line.
- When you say a hash changes (a rebase, an amend), give each commit its short hash in `sub` and keep the label a spoken name: the box then shows the old and the new hash.
- Label a node with words you will say (`new tip`, `your first commit`), never a hash or a letter alone: the node lights when a sentence says its label.
- Say every node's label in its own words in some sentence. A node no sentence names stays an empty dashed box, and an edge shows only once both its nodes do, so its edges stay hidden too. A merge needs both parents said before the sentence about the merge commit.

## Table

- A table you chose is two to four short measures of a few things: at most 4 rows by 4 columns, each cell 1 to 3 words. The voice says the verdict, never the cells, and a fifth row is a sentence.
- A table the user asked for is drawn as asked: every row and column they named, up to 8 rows by 6 columns on one board (the server reports more, never refuses it; two tables hold more). Their request wins over the 4 by 4 limit and over the rule below.
- Rows that are steps, parts or states, or events between actors, belong on a sequence, a map, a flowchart or bars, or in plain sentences, unless the user asked for a table.
- A plan, itinerary or schedule where each item has a value (days with costs) is bars when the cost decides, or a table of up to about 7 rows, one for each day or task, when several columns matter. It is never a sequence: nothing in it is between actors.
- A word longer than 22 characters in a cell cannot wrap: the stage scrolls the table sideways or, on a phone, makes each row a card, and a `board:` line names the word. Shorten it.
- When the user says a board is drawn wrongly (overlap, cut off), the fault is the page's: say so in one sentence, do not resend the same cells, and give the facts in another shape.

## A picture of a physical thing

- No board draws a picture or drawing of a physical or spatial thing (the Earth and the tides, a room, an engine). Say so in one plain first sentence.
- A flowchart or a map is not a picture: never let boxes with arrows stand in for a spatial layout.
- Then give the facts in words, a small table of the parts, or a sequence of causes when there is a real process. When the user has an image, a `page` file in `--code` shows it.

## No board

- A yes or no, one number, a repeat, a recap, a thanks and a go-ahead carry no board: two or three plain sentences.
- Never put a number, a file or a test result on a code board or a table to look thorough.

## A refused board

- A board the tool refuses is not on the stage and has no chip. The `board:` line after `sent` says why.
- Resend only that board for the answer already given, and never say the answer again: `reply --call="<call id>" --board-for <answer number>` with the `[[show ...]]` block alone on stdin (no turn id).
- The board is shown with that answer, whole, with a chip and no cue; a point or verb in it is dropped with a `board:` line, and any words are dropped too. It uses no answer number and no turn, and a board refused again comes back with the same `board:` lines.
- An answer a correction replaced was never shown on the stage: a repair for it is refused.
- A reply with no `--board-for` and no sentence is still refused (`a board needs a sentence`).

## After a correction

- A turn that corrects an earlier answer (`replaces`, a `while_working` addition, "no, I meant...", "change X to Y") redoes the board that answer showed: the corrected values, the same columns and rows, the same kind of board, unless the user asked for a different view.
- Never replace it with a narrower board of one column (a bar chart of one figure for a table). Say the changed cells in the speech.

## Nudges

- `reply` prints a `board:` line when an answer holds more than 3 key points, a board's title is over 5 words, or the first board comes after more than one sentence. Cut it in the next answer. An answer that carries `[[walk]]` (one step of a step-by-step walk) with two new boards is refused whole: nothing is shown or said, the turn stays open, and the `board:` line names them; send it again with one.
- Markdown in the answer (emphasis, backticks, bullets, link targets) is shown as plain text and a `board:` line says so; a board's own table cells and code lines are never changed.
- A table with a header and no rows is not shown. A flowchart node with a `role` the drawing does not know is drawn as plain code, and a `board:` line lists the roles.
- A point at a code board partly outside the lines shown is clipped to them, with a `board:` line.

## Mermaid

- A call draws no Mermaid. A Mermaid graph or state diagram you write is turned into a map, and any other kind is not shown. Write the JSON spec.
- On the map a Mermaid subgraph has no box: each of its parts says under its label which subgraph it is in.
- An arrow to or from the subgraph joins the parts at its ends, and a verb or a point can name the subgraph to bring or light all its parts.
- A Mermaid link keeps its look: a dotted one is dashed, `<-->` has a head at both ends, `---` none, and `~~~` is no arrow. A `<<choice>>` state is a decision.

## Screen

- A screen board is the one way to annotate a screenshot: never draw one again as a scene or a map, or put marks on the image file. It is a spotlight spec (the `spotlight` skill of the pages plugin): its screenshots or HTML screens, each with its parts, made before the call (capturing screens takes minutes).
- The screenshot fills the stage. The part being said has a dashed amber ring and a small balloon with its number, title and text, placed on an empty area beside it; one balloon at a time, nothing dimmed.
- Write the title in a few words and the text in one line: the sentence being said is under the stage already. A step with several `notes` is one part per note, each with its own balloon.
- `[[spot: 3 | Here | One line]]` puts those words in part 3's balloon for that sentence.
- Each part comes in with the sentence that says its title (more than half of its words), so say the titles.
- `[[point: part 3]]` (the parts are numbered in the spec's order) or `[[point: part "Press Create"]]` lights one.
- It is the way to show a site that refuses to be framed (Jira, Confluence, GitHub): its screenshots, never the page.

## Build-up

- A build-up explains code by rebuilding it one piece at a time: each step says why a piece is needed, then shows it. It is the board for a change (a PR, a branch, code an agent wrote) or a proposed solution that a person should follow piece by piece. The `build-up` skill says how to order the pieces and write the causes.
- Its source is a spec in `--code`, made and checked before the call: `webcompanion buildup pieces BASE..HEAD --full` lists the numbered pieces, the spec orders them, and `webcompanion buildup check SPEC` must pass. The spec's format is webcompanion's `docs/buildup.md`. A built file (`webcompanion buildup build SPEC`) is shown as it is.
- `[[show buildup: limit.json | Daily limit]]` puts the board up at its first frame: the first file as it was, with nothing lit. A spec with errors is refused with a `board:` line that holds the checker's first error.
- The board shows the whole file in an editor: the files as tabs on top, a minimap at the right edge, and a bar under the code with the step numbers and the controls. Each step's reason stands on a card over the code until the reader continues; then the new lines come in.
- **Put it up with one short answer and leave the steps to the reader.** One or two sentences say what the change does, then the answer ends:

  `[[show buildup: limit.json | Daily limit]] This change refuses an order above the client's limit, in five steps. Each step waits for you.`

- Never walk a build-up with `[[walk]]` answers and never say a step's cause yourself. The reader steps it with the board's main button, Space, ← and → or a spoken "go on". When a reason opens, the call page asks the server for that step's voice (`POST /api/build-part`): the step's `why` and `then`, word for word, with no turn of yours. The next step's voice is made ahead.
- A question asked while it is in front pauses the board and reaches you with `on_screen`: the step, where it stands and the file in front ("On screen: build-up Daily limit, step 3 of 5, its reason open, file shop/limits.py").
- **A code question during a build-up is answered on the stage, never as a wall of text.** Say at most two sentences and show one board:
  - a `code` board for lines the change does not touch, `at <rev>` when the old version matters (what a step replaced, how it was at the base);
  - a `change ... since A..B` board for lines the change touches.
  Read the files by absolute path in the clone the build-up was made from. The build-up stays behind the board as the reader left it, and the stage brings it to the front again when the answer ends, unless the reader picked another board meanwhile. Never point at the build-up in the same answer as a code board.

  `[[show code: ~/scratch/ledger/flags.py at base | The flags step 3 replaces]] Before this change two Ledger flags chose the path. Step 3's Acme enum takes their place.`

- Any other question is answered as any question. `[[point: step 3]]` shows step 3 with its lines lit; with no point the board stays where it was. The reader goes on from there.
- Points move it: `[[point: step 3]]` to step 3, tab A, `[[point: step 3 B]]` to tab B, `[[point: step 3 B lines 10-12]]` also marks lines by the number on screen, `[[point: rest]]` shows the files left to the end, and `[[point: before]]` the first frame. Its sentences never step it.
- A point at a step shows the old code that step replaces: the lines its moves take out stay as struck "was" rows above their replacement, and a step whose spec has a `was` field stands on its reference tab, marked "old code", with that range lit. A point at another step takes them away.
- While the voice says a sentence the board already shows, the reader strip under the stage stays empty.

## Depth

A depth board is a document read by zooming: one picture of the whole whose parts open into their own pictures as the camera goes in (canvas's `depth` manifest, `$SKILL_DIR/../../docs/depth-contract.md`). It is for a big domain or a whole system the reader explores, and for an answer that is a whole argument, with its parts and the proof on each leaf. Stay on it for the whole call and move the reader with go, spot, trace and find (the section after this one), instead of putting up new boards. Make the manifest before the call and check it with `webcompanion-canvas check`; `webcompanion-canvas outline MANIFEST --index` prints each node's id, depth, tone, title and summary, which is what you steer by.

- `[[show depth: docs/tour/depth.json | The tour]]` puts it up: a one-line tag, the manifest is a file under `--code`, and no body follows. A manifest the canvas refuses is not shown, and a `board:` line quotes why.
  Its levels are scenes drawn as flows, hubs, stacks, loops, lanes and timelines (`canvas/references/depth-contract.md` section 3b): `[[go: id]]` takes the nodes' `id`s, and a go to an alias lands on the part it stands for.
- `[[go: leak-under-the-sink]]` flies the camera to that node and its text opens. It goes to the board named last, or the one that holds the id; `[[point: node ID]]` does the same.
- `[[go: oven-fan, oven-door]]` fits several nodes at once. `[[go: all]]` goes back to the whole document (the root).
- `[[go The tour: why-draughty]]` names the board; the ids follow the last colon.
- Only a tag moves the camera. A sentence that says a node's title or id does not, and the sentences do not bring the board in part by part. At the end of an answer the camera stays where the last `[[go]]` left it.
- An id the document does not have drops the tag with a `board:` line that names the three nearest ids; no frame is made for it.
- Put each `[[go: ...]]` before the sentence about that node, as a point is, so the camera is there when the voice says it.
- The reader who zooms by hand takes the camera: the stage stops following the voice and shows Back to the voice, which gives it back.

## Moving attention: spot, trace and find

One board stays in front while the voice moves the reader's eye around it. Three tags do it, on every board that `[[point]]`
reaches (depth, world, screen, map, flowchart, sequence, table, code, change, bars, graph). Each takes the keys point takes on that
board; a bare id reads as the board's own kind of part, so `[[spot: oven]]` is `node oven` on a depth board.

| Board | A bare key means | Example |
|---|---|---|
| depth | a node id | `[[spot: oven]]` |
| world | an entity id or name, `ID#part` or `ID/node` | `[[spot: jobbook#job-list]]` |
| screen | a part number or id | `[[spot: 2 \| Send]]` |
| map | a box id (else a zone or route of that id) | `[[trace: page > talk > store]]` |
| flowchart, graph | a node id | `[[find: Where is the check? \| b]]` |
| sequence | a step id | `[[spot: a3]]` |
| table | a row number, else a row's first cell | `[[spot: 2]]` |
| code, change | a line or `A-B` lines | `[[spot: 40-41]]` |
| bars | a bar id | `[[spot: redis]]` |

- `[[spot: K, K | title | text]]` rings each part with a pulse and dims the rest of the board. With a title (and an optional text) a balloon beside the first part says it. Use it for the part a sentence is about.
- `[[trace: A > B > C]]` runs a light from part to part, ringing each as it arrives; at the end every part of the trace stays ringed. Use it for a path: a request, a release, data moving.
- `[[find: question | K | hint]]` asks the reader to tap a part. Its question is said aloud and ends the answer: anything after it is left out with a `board:` line. The stage shows the question in a banner and waits; a wrong tap is told so, the hint shows after two, and a right tap (or Give up) comes back to you as the reader's next turn (`Found it: <part>` or `Gave up on: <question>`). Ask one when the reader has seen enough to find the part, never as the first thing.
- A board title may stand before the colon, as with point: `[[spot The tour: oven, sink]]`. A key the board lacks drops the tag with the nearest keys; all keys of one tag are on one board.
- Each tag is one step of the board's scene and fires on the word after it, as point does: put it before the sentence about the part. On a depth board, combine it with `[[go: ID]]` when the part is inside another: go first, then spot.
- The stage keeps the reader's score beside the board: a tick on every part they have seen (lit by the voice or opened by them), how many of the parts in view they have seen, the deepest level on a depth board, and the finds they got. A screen board and a world carry no score. Nothing to write for it.

A tour of a whole system on one depth board, one answer:

    [[show depth: docs/workshop/depth.json | The workshop]] This is the bicycle workshop as one picture.
    [[spot: suppliers | Nine suppliers | Frames, wheels, tyres and small parts.]] Everything starts at the nine suppliers.
    [[trace: suppliers > intake > stockroom]] When a van comes, the receiving desk counts the boxes and books them into the stockroom.
    [[go: stockroom]] Inside, the stockroom is four aisles and one card index. [[spot: stockroom-index]] The cards stand by part number.
    [[go: all]] [[find: Where does a mechanic ask for a part? | hatch | It sits beside the stockroom.]]

## World

A world board is one stage for the whole call: the things a topic is made of (entities), which the voice moves through.
It never opens a second board for a new question: it grows, morphs, opens and flies. Pick it for a big domain, a system
that has pages, or a talk that will move between several questions; the rulebook in `SKILL.md` ("One world for the whole
call") says which form and which tag each kind of question takes.

**Before the call: write the world file.** `world.json` sits in the project (`--code`) beside its media files:

    {"title": "The workshop and its job book", "form": "flow",
     "entities": [
      {"id": "suppliers", "name": "9 suppliers", "line": "frames, wheels, tyres, small parts"},
      {"id": "stockroom", "name": "parts stockroom", "line": "four aisles and one card index", "state": "ok", "pill": "3,180 parts"},
      {"id": "stockroom-key", "name": "cage key", "parent": "stockroom"},
      {"id": "workshop", "name": "Spoke Street workshop", "media": {"kind": "zoomable", "src": "workshop.json"}},
      {"id": "jobbook", "name": "Job book", "hidden": true, "media": {"kind": "page", "src": "jobbook.html"}}],
     "relations": [{"from": "suppliers", "to": "stockroom", "kind": "ribbon", "label": "van"}],
     "times": [{"label": "spring 2031", "states": {"stockroom-key": "warn"}}, {"label": "autumn 2031", "show": ["jobbook"]}]}

- An entity has an `id` (letters, digits, `.`, `:` or `-`), a `name`, and may have `line`, `icon`, `state` (`ok`, `warn`,
  `bad`), `pill`, `say`, `parent` (an entity it sits inside, opened in place by `[[go]]`) and `media`.
- `media.kind` is `zoomable` (`src`: a Zoomable manifest, drawn by the real Zoomable engine), `page` (`src`: a live page file),
  `image` (a screenshot with `regions`), `code` (`path`, `start`, `lines`) or `table` (`cols`, `rows`).
- `form` is the starting form: `flow` (the default), `table`, `hub`, `stack`, `timeline` or `zoom`. `times` gives the time
  axis `[[time]]` moves along. `"hidden": true` keeps an entity off the stage until `[[grow: ID]]` brings it in, with its media.
- Check it with `webcompanion-canvas world check world.json` and see it with `webcompanion-canvas world build world.json --out DIR`.
- A page is a file in the project, never a site: copy it in (a site that refuses framing draws as an empty board). Read its
  keys and routes with `webcompanion-canvas parts PAGE`: a page that marks `data-part` gives them at once; one that does not
  gets named landmarks (header, nav, main, sections, headings). For a Zoomable, `webcompanion-canvas outline MANIFEST --index`
  prints its node ids.
- `[[show world: docs/tour/world.json | The system]]` puts it up: a one-line tag, no body. A file the canvas refuses is not
  shown, and a `board:` line quotes why. Show it once; every later answer of the call moves the same world.
- A world draws no legend and no breadcrumb, and the stage draws no row of stops under it (14 December 2026, webcompanion
  1.10.13). The reader moves between levels by zoom alone: pinching or scrolling in on a place goes into it, out past its
  frame goes up a level, and Escape goes up one level too.

**Keys.**

| Key | Names | Example |
|---|---|---|
| `ID` | an entity, by its id or its name | `stockroom`, `parts stockroom` |
| `ID#part` | a part of a page (its `data-part`), an image's region, a table's `row:N` | `jobbook#job-list`, `jobbook#step:6` |
| `ID#A-B` | lines of a code entity | `jobbook-source#40-58` |
| `ID/node` | a node of a Zoomable entity, by its id or its title | `workshop/stockroom-index`, `workshop/Card index` |
| `ID/leaf/part` | a region of a screen inside a Zoomable | `workshop/order-form/send-button` |
A part a page's own script makes (`data-part="step:${s.n}"`) is any `step:<word>`: `jobbook#step:6`. A key the world lacks
drops the tag with a `board:` line that names the three nearest keys, and nothing moves.

**The tags.** Each fires on the word after it, like a point: put it before the sentence about it. Tags with no spoken word
between them are one move, done in the order written.

| Tag | What happens | Example |
|---|---|---|
| `[[go: KEY]]`, `[[go: out]]`, `[[go: all]]` | the camera flies; an entity with children opens in place, a page part is scrolled to and zoomed into | `[[go: jobbook#steps]]` |
| `[[spot: KEY \| title \| text]]`, `[[trace: A > B]]`, `[[find: question \| KEY]]` | as on every board (the section before this one) | `[[spot: stockroom-key]]` |
| `[[morph: FORM]]` | the visible entities glide into `table`, `flow`, `hub ID`, `stack`, `timeline` or `zoom`, each keeping its identity | `[[morph: hub benches]]` |
| `[[open: ID]]`, `[[open: ID /route]]` | a page entity becomes the live page in the world; with a route, its link is followed | `[[open: jobbook /job/J-05]]` |
| `[[click: ID#part]]` | the pointer moves to the part on the live page and clicks it; the page reacts for real | `[[click: jobbook#tab:parts]]` |
| `[[scroll: ID#part]]` | the live page scrolls the part into view | `[[scroll: jobbook#steps]]` |
| `[[note: KEY \| text]]`, `[[note: clear]]` | a note pinned to the part stays while the voice moves on; clear takes every note away | `[[note: stockroom-key \| Without it the cage stays shut]]` |
| `[[grow: ID \| name \| from OTHER \| label]]` | a new entity rises into the current form, joined to OTHER by an arrow with the label; the rest make room | `[[grow: jobbook \| Job book \| from benches \| writes in]]` |
| `[[fly: KEY]]` | the world camera travels to a place: pulls back, crosses, dives in | `[[fly: workshop/stockroom-index]]` |
| `[[time: LABEL]]` | the world moves to that moment of `times`; what changed animates | `[[time: autumn 2031]]` |
| `[[compare: KEY before \| KEY after]]` | the view splits, before and after side by side; linked parts move together | `[[compare: stockroom before \| workshop/stockroom after]]` |

- A board title may stand before the colon (`[[morph The system: flow]]`); with none, the tags move the latest world.
- `[[note: ...]]` is a world note only when a world is on the stage and its words start with a key and a pipe, or are
  `clear`. Any other `[[note: ...]]` stays the conversation's own note.
- `[[open]]` takes a page entity, `[[click]]` and `[[scroll]]` a part of one; a route starts with a slash.
  `[[morph: hub ID]]` and `grow`'s `from` take an entity. `[[grow]]` an id the world already shows is refused: go or spot it.
- Only a tag moves the world. A sentence that says an entity's name moves nothing.
- The reader who drags, scrolls or clicks takes the camera, and the voice waits, as on a depth board.

A tour of a job book (`jobbook.html`, its parts read with `webcompanion-canvas parts`), in one world with the bicycle
workshop that keeps it, over two answers:

    [[show world: docs/tour/world.json | The system]] [[morph: flow]] Five parts carry the workshop, in the order a part moves.
    [[grow: jobbook | Job book | from benches | writes in]] The benches write in one more thing: the job book.
    [[open: jobbook]] [[spot: jobbook#job-list | Open jobs | Each row is one bike in for repair.]] This is the job book itself, a live page. Each row is one repair.
    [[spot: jobbook#day-filter]] These buttons show only the jobs of one day.

    [[open: jobbook /job/J-05]] [[spot: jobbook#job-hero]] J-05 is a touring bike with a bent rear wheel.
    [[note: jobbook#steps | Two steps wait for a part]] [[go: jobbook#steps]] Its steps are the path of one repair.
    [[scroll: jobbook#step:6]] [[spot: jobbook#step:6 | Test ride]] Step six is the test ride, round the block and back.
    [[click: jobbook#tab:parts]] [[spot: jobbook#parts-list]] The parts tab lists what the steps take from the shelf.
    [[go: all]] [[find: Which tab brings you back to every job? | jobbook#tab:list | It is the first tab.]]

## Page

- A page is shown whole, all at once, so it is for a thing that already exists (a README, a running app, a document the user asked to see), never for an explanation you built.
- It goes in the answer with `[[show page: ... | title]]`, before the sentence about it. The voice brings it forward there and on every replay.
- A page put up with `stage.py show` during a call opens behind the board in front and the voice can never bring it forward. The tag takes over a copy of the same page already put up by hand.
- A page has nothing to point at.
- An email or draft the user will copy is the one page you do build: write it to a .txt file in --code and show it as a page, and never leave an unrelated board in front during a draft turn. A .txt page keeps every line break (a .md page is rendered, so a single line break is lost) and does not wrap a long line.

```
[[show page: draft.txt | Email to Sam]] Here is the email, ready to copy.
```
- Never show a page from a site that refuses to be framed (Jira, Confluence, GitHub, sign-in pages): it draws as an empty board. Give the link in the answer instead (`skills/stage/SKILL.md`).

## Retired: scenes and stops

- The scene tag and the four stop tags (check, guess, say back, deeper) are retired: never write them.
- The stage reads your text, so a page of cards beside it splits the user's attention, and a card of buttons in the middle of an answer breaks it.
