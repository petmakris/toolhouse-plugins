# Job 3 — Review a deck on its step-through page

A deck is reviewed in one place only: its **step-through page** (decided 14 December 2026; the canvas
review, the separate `/deck` skill before it, and contact sheets of PNG frames are all retired: "these
PNG files are very difficult to process"). The page holds the live deck in present mode on the left
and, on the right, every press of the deck slide by slide: the slide opening, then each reveal, named
by its heading. Clicking a step jumps the deck there; Back, Next and the arrow keys walk them.

## Opening a deck for review

1. **Resolve the deck.** A folder means the `.html` inside it with the same name as the folder. A path
   that does not exist, or a topic instead of a path, means there is no deck yet: create it first
   (Job 1). Never answer "I only open existing decks".
2. **Load the house style** as in *Before anything else* in `SKILL.md`, and tell the user in two or
   three lines which limits will bind the next edit.
3. **Write the page** next to the deck:

   ```bash
   "$(pages-run root)/skills/slides/bin/deck-steps" <deck .html or folder>
   ```

   It writes `<deck folder>/assets/steps.html` and prints its path. The page reads the deck each time
   it opens, so it is written once per deck and never goes stale: after an edit the user reloads it.
4. **Give the link** the way the user shares files. The page and the deck must be served from the same
   place (the deck folder, copied or served whole), because a browser lets the page read the deck only
   then; opened apart, the page says so.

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
