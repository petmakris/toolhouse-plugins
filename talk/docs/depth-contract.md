# Depth documents: the shared contract

The spec the canvas engine, talk and stage, and the skill text share. Where the code and this text disagree, the code
wins. The engine is in the webcompanion package's `canvas/` folder: `check_depth`, `outline_index` and `prepare` in
`depth.py`, the document's rules in `depth_v2.py`, the placing in `scene_layout.py`, and the page in `canvas-depth*.js`
and `.css`. `skills/canvas/tests/fixtures/scene-mini.json` is the invented example the tests use.

- **Page data.** `prepare` removes `from.repo`; the rest of `from` stays in `DATA.depth` and the page ignores it.
- **Drawn frames.** A part draws its scene only while it is open, breadth first, at most 72 frames in all, so a tree of
  any depth never costs more than that. This keeps every CSS number under 1e5 and every scale under 10
  (`tools/depth_check.py` checks it during a flight).
- **Camera API.** `go` rejects when a hand or another `go` takes the camera; `animate: false` cuts. `out` goes to the
  parent of `reading()`. A standalone page writes `#node-<id>` to the address after a `go`; an embedded one never writes
  history and never saves or restores its view. `u` goes out one layer, Shift+0 reads the layer, Enter on a focused frame
  opens it.
- **Page hooks in canvas-page.js.** `hooks.range`, `hooks.path` and `hooks.user`; `animateTo(view, ms, done)` calls
  `done(true)` on arrival and `done(false)` when `stopAnim` cancels it; `stopAnim(true)` (the wheel, a press) is what
  reaches `hooks.user`.

---

## 3. The data format

### 3.1 Manifest

```
{
  "id": "house-tour",                            // required for the page's storage keys
  "title": "A house tour: what is sound and what is not",
  "subtitle": "...",                             // optional
  "depth": { "format": 2, "root": <node>, "start": "<node id>", "icons": {...}, "states": {...} }   // section 3b
}
```

`depth` excludes `groups` (non-empty), `session` and `comments` ("depth: not supported with ..."). An id matches
`^[a-z0-9][a-z0-9-]{0,63}$`, is unique across the tree and is not `all`.

### 3.3 Blocks (a leaf's `plate.blocks`)

| kind | fields | notes |
|---|---|---|
| `text` | `text` | at most 400 characters |
| `bullets` | `items[]` | at most 6, each at most 140 characters |
| `code` | `title`, `lang`, `start`, `lines[]`, `href`, `note?`, `from?` | `lines` is the existing token form: `[[text, "#hex"], ...]` or `{"t": [[text,"#hex"]...], "hl": true}`; A line of up to 70 characters fits one row at the code font; a longer line wraps onto a second row (a warning above 70, an error above 140). `from` is `{"repo","ref","path","start","end"}`, read by `tools/depth_code.py` only and dropped from the page data. |
| `chips` | `items[]` of `{kind, label, href, sub?}` | `kind` in `CHIP_KINDS` (`canvas.py`), `href` https or `#id` |
| `status` | `rows[]` of `{label, tone, note?}` | `tone` in `STATE_TONES` (the existing state vocabulary) |
| `table` | `cols[]`, `rows[][]` | at most 8 rows and 4 columns; a cell is a string or `{"t", "to"?: node id}` |
| `figure` | `value`, `unit?`, `line?`, `src` | `value` may be `"Not measured"` |
| `quote` | `text`, `who`, `date`, `href` | `href` is required and must be https. Text is verbatim. |
| `svg` | `svg`, `alt` | a drawing from `webcompanion draw svg`. Must start with `<svg`, contain no `<script`, no `on*=` attribute, and be at most 60 KB. |

Every leaf is proved: its plate holds a `ref`, a `code`, a `quote`, a `screen`, or a block with a `src` (a string naming
where it was read).

### 3b. The document and its scenes

Every level is drawn as a **picture of one idea**: a flow, a hub, a stack, a loop, lanes, a timeline. A part has a name, an icon, a state and one short line; the relations between parts are drawn as ribbons, calls and triggers with beads on them; zooming into a part opens ITS picture in place. Text is one short line per part; paragraphs, code and tables live only on a leaf's plate. `depth.format: 2` is required: it is the only format.

```
depth = { format: 2, root: Node, start?: id, icons: { key: "data:image/..;base64,.." }, states?: { ok|ready|warn|bad|idle: { word } } }
Node  = { id, name, line?, say?, icon?, shape?, state?, pill?, badge?, count?, slot?, n?, opens?, scene?, children?, plate? }
Scene = { kind: flow|hub|stack|loop|lanes|timeline|field, caption?, cols?, lanes?, steps?, bands?, groups?, rail?, links, legend? }
Link  = { from, to, kind: ribbon|call|trigger|rail, bead?, weight?: 1..6, state?, via?: { from?, to? } }
Plate = { caption?, blocks: [1..3 blocks, one of them the proof] }   // the blocks of section 3.3, and `ref` and `tree`
```

- **Names, not sentences.** `name` is a noun (28 characters; an identifier such as `knowledge-funnel.yml` 40, wrapped at `-`, `_`, `/`; none of is, are, was, were, has, have; never a sentence or "steps 3 to 6"). `line` 48, `pill` 22, `badge` 6 (mono), `say` 200 (the claim: talk and stage read it as the summary). `outline_index` returns `title = name`, `summary = say or line`, `tone` from `state`, and leaves out aliases.
- **A node is a container (a `scene` and 2 to 28 `children`), a leaf (a `plate`), or an alias (`opens: <id>`, drawn with a corner arrow, a click or a `[[go]]` lands on the owner).** Depth is at most 8 layers.
- **Nobody writes x or y.** `x y w h levels scale lay` are refused: `scene_layout.py` places every part at build time in a 1600 x 1000 space (su): flow (at most 5 sub-columns, ribbons merged into trunks of at most 48, a barycentre sweep against crossings), hub (one `hero` centred, parts on two arcs), stack (2 to 5 bands), loop (3 to 8 parts on an ellipse, the last linked back to the first), lanes (2 to 5 lanes, 3 to 7 steps), timeline (stations alternate about an axis), field (clusters of tiles sized by `slot.weight`, a rail required, level 2 or deeper, at most 4 in a document: the last resort). `slot` holds only what the parent's kind reads: `col row lane step band group side order weight`.
- **Every part is connected.** In every kind but `field` each part is touched by a link or stands in the `rail`; a flow has no ribbon running right to left and is never a pure chain of more than 5; a hub's links all touch its hero; a stack's bands are linked to their neighbours; a lanes scene has a link that crosses lanes.
- **Shapes.** `card` 320 wide and as tall as its words (88 and up; in a column narrower than 270 it stands up, the picture over the words), `card-compact` (76 and up, no line), `hero` 320 x 236, `medallion` 132 wide (a disc, the name under it), `step` (a disc), `tile` (by weight; a field shrinks all its tiles together until its clusters fit), `bead`. A scene holds at most 12 heavy parts (card, hero) and 22 light ones (a field up to 64 tiles), at most 18 links, at most 140 words in view (a scene over 140 words drops lines, never the picture). Two heavy parts or medallions of one scene never share an icon.
- **Cross-level links.** A link lives on the lowest common scene and may carry `via: { from?, to? }` naming a deep id; `prepare` derives a port on the frame edge of every scene down that chain (left for incoming, right for outgoing; more than six merge into "+N"). A click on a port flies to the other end.
- **Faces by size on screen.** The card of a part is a dot (under 28 px), a token (icon), a label (icon and name), a glance (icon, name, pill, line) and, from 520 px wide, opens into its scene (smoothstep 520 to 760 px) or plate. A container's face shows a peek of its children (a hero shows their icons, others a row of state dots). Only the part under the centre of the view opens among equally big siblings; a scene wider than the window fades its own furniture as the one inside takes over.
- **Dots are state.** `ok` 2.4 s a cycle, `ready` 5.6 s, anything else stands still; they stop while the view moves and under `prefers-reduced-motion`; at most 40 animated paths. A trigger is a bolt bead and a pulse, never dashed.
- **What the layout does so the author need not** (polish, 10 December 2026). A flow's columns are 224 su wide with 90 su between them at five columns and up to 320 with 120 below that, so a labelled bead has room; a bead wider than the free run at its point is a check error that says how many characters fit, and two beads never lie on each other (the later one slides along its curve, then steps off it). A column too full turns its cards compact before anything is reported, and so does a column whose joined neighbours would have under 26 su between them. A scene with one or two parts a column draws its cards large (`lay.v: "poster big"`: a 96 su picture over the words). A link that skips a column takes that column's nearest gap, level, and never runs under a part it does not touch; a link meets a medallion on its disc. A long identifier (`lay.id`) is set smaller and breaks after `_ - / .`. A field tries one to four shelves and shrinks all its tiles together (`lay.k`, down to 0.56) until every cluster holds its own and is at least as wide as its title; only the bottom shelf draws a line to the rail. The rail's title sits on its top edge, so nine members fit. A part with `n` shows the number where its picture would be and needs no icon; a tile shows a pill only when one is written on it. Captions run to 160 characters on two lines; a field may hold 320 words, any other scene 140, counting only the words in view (a line only on a card or a hero). The legend sits in the header band (960, 22, 580 wide) and must end above the column headers. The root frame carries no rollup pill and no state strip, and a column header shows its states only from four parts up.
- **Polish, round 2** (10 December 2026). A link that runs back (right to left) takes the gaps of the columns it skips, as a forward one does. A column title wider than its column (about 10.6 su a character, plus its count) is a check error. The line from a part to its port runs level to the frame's edge; where another part stands in its way only a stub at the edge is drawn (`px` is then 44 su from that edge). A tile's words are set in the parent's units, so a tile that shrank to fit its field keeps a 12 to 15 su name over two or three lines and its picture gives way; a tile shows its name from about 63 px wide on screen and carries no pill. Beside a part that is open, its big neighbours are drawn as quiet cards (`aside`) wherever they do not lie under the open frame, so a half-width leaf keeps its surroundings. A name breaks after `_ - /`, never after a dot.
- **Baked data** (`prepare`, deterministic): `lay {x,y,w,h,shape}` on each child, `scene.lay {heads, legend, rail, bands, lanes, clusters, axis, ticks, track, links:[{from,to,kind,c,d,w0,w1,s0,s1,dur,bead,arrow}], ports}`, `peek`, `rollup {state, n}`.
- **Check.** `webcompanion-canvas check` runs `check_depth` (`depth_v2.py`) including the layout's capacity and margins. `tools/depth_check.py PAGE --from A --to B` checks a page as pictures (connections, words, images, text size, animated paths, text-to-picture area, the root's first view) at 1440 x 900 and 390 x 844, light and dark; `--sample N`, `--text-hidden`.
- **Talk and stage**: `[[show depth: file]]` and `[[go: id]]` use `outline_index`.

## 5. The camera API and its messages (the page)

`window.canvasDepth`:

```
view()                       -> { cx, cy, Z, x, y, z }
nodes()                      -> [{ id, parent, title, depth, tone, leaf }]       // authored nodes only
reading()                    -> id | null     // the deepest node under the centre whose s >= 0.4
focus()                      -> [id, ...]     // path root -> reading()
go(target, opts)             -> Promise       // resolves on arrival; rejects on cancel
     target: id | [id, id, ...]        (several: fit their union)   |  'out'   (parent of reading())
     opts:   { framing: 'read' | 'fit', animate: true, ms }
out()                        -> go('out')
on(event, fn)                // 'arrived' | 'user' | 'ready'
setView({ x, y, z })         -> bool          // webcompanion 1.7.0: cut to a view view() gave, clamped; no depth:user
parts(leafId?)               -> [{ id: 'LEAF/PART', leaf, part, title }]    // 1.7.0: the regions of screen blocks
```

**A screen inside the picture** (webcompanion 1.7.0). A leaf's plate may hold
`{kind: "screen", src, alt, parts: [{id, x, y, w, h, title}]}`: a real screenshot (a `data:` URI or an image file
beside the manifest, inlined by the build) with up to 12 named regions in image pixels. The page draws each region as
`.dn-region-part[data-id="LEAF/PART"]`; a screen proves its leaf. Talk's stage lists the regions as nodes `LEAF/PART`
under their leaf, so `[[spot: signin/email]]`, `[[trace]]` and `[[find]]` ring a region; a camera cue at a region
goes to its leaf. When the same depth board is shown again with more parts, the stage keeps the view with `view()` and
puts it back with `setView` after `depth:ready`, and rings the new parts once ("grows in place").

Framing: `fit` fits the node's box at 90% of the usable area. `read` (default for one id) is `max(fit, 1.1 · open_s / S)`; if the node then does not fit the window, it is anchored at its top left with a pad (12 px narrow, 24 px wide). The root always uses `fit`. An unknown id: `go` resolves false and posts `depth:missing`.

### 5.1 Messages (stage and page, same origin only)

| direction | message | when |
|---|---|---|
| stage to page | `{ type: 'depth:camera', seq, nodes: [id, ...], framing?, animate }` | a camera cue, a re-send |
| page to stage | `{ type: 'depth:ready', nodes: [{id, parent, title}] }` | once the layout is made |
| page to stage | `{ type: 'depth:arrived', seq, nodes }` | a flight ends or a cut lands (only the newest `seq`) |
| page to stage | `{ type: 'depth:missing', seq, id }` | an id the page does not have |
| page to stage | `{ type: 'depth:user' }` | first wheel, drag, pinch, key or button after any programmed move |

The page listener is installed only if `window.parent !== window`, and accepts only `e.source === window.parent && e.origin === location.origin`. It posts with `targetOrigin = location.origin`. A new `depth:camera` while a flight runs retargets from the current view. A hash change `#node-<id>` still works as the fallback and for standalone deep links. Names avoid `stage:zoom`, `[[focus]]` and `deeper`.

---

## 6. Python side of the format (`webcompanion/canvas/depth.py`)

```
outline_index(root) -> [{"id", "title", "summary", "parent", "depth", "leaf", "tone"}]   # authored nodes, preorder
check_depth(m: dict) -> list[str]        # errors as canvas.check does, "depth.root.children[1].name: ..."
warnings(m: dict) -> list[str]           # printed to stderr after `ok`
prepare(depth: dict) -> dict             # section 3b, "Baked data"
```

`webcompanion-canvas outline MANIFEST [--tree | --index]` prints `id | depth | tone | title | summary` (the talk model
reads it) or an indented tree.

---

## 7. Talk: the board, the tag, the compile (`SK/talk/talk.py`)

### 7.1 Tag grammar

```
[[show depth: tasks/house-tour/depth.json | House tour in layers]]      one-line tag; the manifest is a file under --code
[[go: oven-door]]                                                the board named last, or the one holding the id
[[go: oven-door, oven-fan]]                                   the camera fits both
[[go: all]]                                                             the root: the whole document
[[go House tour in layers: pantry]]                                       board named; the id list follows the LAST colon
[[point: node oven-door]]                                        works too, unchanged
[[spot: oven-door | The door | It seals at 200 degrees.]]       rings the node and dims the rest; the balloon is optional
[[trace: kitchen > oven > oven-door]]                            a light runs node to node
[[find: Which part keeps the heat in? | oven-door | hint]]       the reader taps the node; ends the answer
```

spot, trace and find are not depth-only: they work on every board `[[point]]` reaches, and compile into a frame whose
`focus` is the keys and whose `att` tells the stage how to draw them (the talk plugin's `skills/stage/SKILL.md`). On a depth
board the camera moves for them only when a part is not in view; put a `[[go]]` before them to choose the framing.

Only a tag moves the camera. A refused id is a problem line with the nearest ids: `go not shown: no node "oven-doo" in "House tour in layers"; nearest: oven-door, oven-fan, oven`. The frame cue is dropped, so no camera cue exists for it.

