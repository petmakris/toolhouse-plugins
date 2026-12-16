# Recipes: slides that show

A slide shows the thing. It never explains it in boxes of prose. Two panels of sentences side by
side ("what it did", "what is needed") are a document laid out on a slide: the room reads them,
finishes before the speaker, and stops listening. It was turned down on sight (14 December 2026:
"fundamentally wrong, because it should contain a diagram or visuals instead of just text
structured in boxes").

Before writing a slide, name the recipe it follows. If none fits, draw a diagram (a map, a
sequence, a before and after) or show a real capture. Do not fall back to callouts. The deck the
decks folder's `README.md` names as the reference shows what good looks like: open it first.

Call a recipe by its name: "use the map and screen recipe".

## R1 · Map and screen

**For** the problem slide or the "what changed" slide of a feature: who talks to whom, and what the
person using it now sees.

**Shape**

1. **The map, top band (y about 130 to 240).** Three to four `.nodebox`es in one row, one per real
   system, named as the people in the room name it. Each node has three lines: the system's name in
   `b`, what it does in this story in `span`, and its technical name in `code` (`backend`,
   `depot`). Outside systems take `.src`.
2. **Wires labelled with the real call.** A `.wire` in the `.wire-svg` between nodes, and above
   each one a mono label (`font: 500 13px var(--mono); color: var(--accent)`) holding the real
   endpoint, method or event: `PUT /returns/{id}/decision`, never "calls the API". A new
   call is marked ` · new`.
3. **The real screens, under the map.** Crops of real captures (a Capture frame, a screenshot of the
   running app), never a mock-up. One crop per case, stacked: the case that changed first, the
   case that stays as it was second. Crop to the part that matters, a band about 6:1, and show it
   1000px wide with a rounded border and a soft shadow. Ring the one area that differs with a
   3px `var(--wrong)` rounded outline, at the same place on both crops, so the eye compares like
   with like.
4. **A caption to the left of each crop**, 200px wide: who this case is, bold, in a few words;
   under it one sentence of what they see, in `--mute`.
5. **The title names the topic and the fact**, as the reference documentation would: "Depot accepts or refuses returns for the Acme parcels it handles". Never a narrated change ("now decides").
6. **Reveals:** the map nodes and the first wire, then the second wire, then each screen.

**Never** on this slide: a `.callout` pair of sentences, a `.defstrip` used to define a word the
map already shows, a table.

**Assets:** keep each crop's source in `assets/<topic>/` and embed it as a `data:` URI. Note in
`notes.md` which capture and step each crop came from.

**Worked example:** the slide below, with invented names.

```html
<div class="nodebox k3" style="left:25px;top:162px;width:280px;height:66px">
  <div class="ic"><svg …/></div><div class="tx"><b>Depot</b><span>Acme's warehouse system</span><code>decides</code></div></div>
<div class="place" style="left:147px;top:132px;width:330px;text-align:center;font:500 13px var(--mono);color:var(--accent)">PUT /returns/{id}/decision</div>
<svg class="wire-svg" viewBox="0 0 1280 720"><path class="wire draw" pathLength="1" d="M320,195 L515,195"/></svg>
<div class="place" style="left:25px;top:270px;width:200px"><b>⚡ A parcel Depot handles</b><span>The shop has no Refuse and no Refund.</span></div>
<div class="place" style="left:255px;top:270px;width:1000px;height:166px;border-radius:10px;overflow:hidden;border:1px solid var(--rule)">
  <img src="data:image/png;base64,…" style="width:1000px;display:block">
  <div style="position:absolute;left:748px;top:27px;width:210px;height:38px;border:3px solid var(--wrong);border-radius:8px"></div></div>
```

## R2 · Build-up

**For** any slide that would show code: a change, a feature's code or a proposed solution. One short quoted block
stays a `pre.code`.

**Shape**

1. **One spec, the real diff.** Cut the change with `webcompanion buildup pieces BASE..HEAD`, write the spec, and run
   `webcompanion buildup check` until it passes: every changed line stands in exactly one step. A proposal is cut
   from its folder with `pieces --proposed DIR`.
2. **Cause, then code.** Each step opens with why the piece is needed, in the room's words. The `then` line says what
   the piece is. Tests come right after the behaviour they prove.
3. **Signature level.** Fold bodies that the story does not need. A fold keeps a label of at most 8 words.
4. **Slides of the build-up.** `webcompanion buildup build` writes the built file beside the deck. Each slide shows a
   run of steps (`data-steps`), about four, so no frame scrolls. `bin/deck-buildup` refuses a frame that does not fit.
5. **Nothing else on the slide.** The board carries the title, the step count, the sentences and the end line.
6. **Reveals:** one keypress per frame, written by `bin/deck-buildup`.

**Never** on this slide: a whole file's diff, code typed into the slide by hand, a legend, a second reveal order.

**Worked example:** the shop's daily limit for each client, in two slides of a deck.

```html
<section class="slide" id="limit-1"><div class="buildup" data-spec="limit.built.json" data-steps="1-3"></div></section>
<section class="slide" id="limit-2"><div class="buildup" data-spec="limit.built.json" data-steps="4-6"></div></section>
```

```bash
WC="uv run -q --no-project --with webcompanion>=1.18.0 webcompanion"
$WC buildup check limit.json && $WC buildup build limit.json -o limit.built.json
"$SLIDES/bin/deck-buildup" talk.html
```
