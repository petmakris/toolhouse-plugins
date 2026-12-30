# Job 3 — Review a deck at its own link

A deck is reviewed in one place only: **the deck itself**, at one link (30 December 2026: "why so many different
things?"; the step-through page of 14 December 2026, the canvas review and contact sheets of PNG frames before it are
retired). The deck carries its **steps panel** (framework 3.13.0): S, or the `☰ Steps` button, presents the deck in the
window with every press listed beside the slide, slide by slide: the slide opening, then each reveal named by its
heading, with the caption said there. A click jumps to that step; Back, Next and the arrow keys walk them; Esc
returns to the scrolling view. The address holds the step (`#slide-5-step-3`), so a reload stays there and a link opens
on one step with the panel open. Editing words in place is the same panel with its Edit text switch (`bin/deck-edit
open`, SKILL.md).

## Opening a deck for review

1. **Resolve the deck.** A folder means the `.html` inside it with the same name as the folder. A path
   that does not exist, or a topic instead of a path, means there is no deck yet: create it first
   (Job 1). Never answer "I only open existing decks".
2. **Load the house style** as in *Before anything else* in `SKILL.md`, and tell the user in two or
   three lines which limits will bind the next edit.
3. **Check the framework.** A deck whose snapshot has no steps panel (older than 3.13.0; `grep -c Deck.panel`)
   is refreshed with `python3 "$(pages-run root)/skills/slides/framework/inline.py" <deck>.html` (a generated deck:
   its build does this). Only a deck that cannot be refreshed gets the old page, `bin/deck-steps`.
4. **Give the deck's link** the way the user shares files: one self-contained file, one link. Point at a step with
   `#slide-N` or `#slide-N-step-K` when the comment is about one.

## Taking a comment

The user names the step ("slide 3, step 2: the label sits on the wire"). A step is the slide as it
stands after that many presses, so "this appears too early" is about the reveal order (`data-frag`).

1. Find the element in the deck's `<section id>` and read its lines raw (`sed -n 'A,Bp'`): the file holds
   `&mdash;` and `&nbsp;` beside their literal characters, so a grep for the shown text misses.
2. **Ground the words before you write them.** A product concept is named as the project's own docs
   name it; when nothing confirms a wording, say it is unconfirmed.
3. **Hold the edit to the house style and the recipes.** A slide that can only be fixed by shaving
   prose needs a picture instead: rebuild it on a recipe from `recipes.md`.
4. **Rules that are not negotiable:** change only the substring you mean, never reserialise the file;
   never touch the framework between its markers; never hand-edit the `/* pdf-export print rules */`
   block; never write `.pg` or renumber `.num`; do not regenerate the PDF.
5. Run the audience pass on the slide whose words changed (`references/audience-pass.md`).
6. Run the theme's `adapt.py` when there is one, look at the changed slide (Layout discipline), refresh
   the shared copy if the user reads one, and tell them which step to reload.
