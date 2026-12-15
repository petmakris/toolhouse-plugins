# The audience pass: every topic opens for a room that knows nothing about it

Decided 14 December 2026, after a deck's first slide on a feature was titled as a question ("Who
accepts or refuses a return") and the presenter found that thirty people in the room could not tell
what the feature was, who asked for it, or why it exists. Run this pass on every deck before the user sees it, and again
after every change to a slide's words.

## The audience

Write for a colleague in the same company who was in none of the meetings. They know the company's
clients and products (a client's name, the product, its everyday nouns). They do not know
this piece of work: who asked for it, the client's own system names, the setting, the workflow step,
the operation names.

## Step 1: the opening of each topic

The first slide of every topic (every item on the cover's list) answers four questions, in this order,
before any diagram of how it works:

1. **Who asked, and for what**, in one sentence: "Acme asked that returns for the parcels its Depot
   system handles are accepted or refused in Depot, not in our shop."
2. **What each name the room does not know is**, in a clause where it first appears: "Depot, Acme's
   warehouse system".
3. **The problem without it**: what goes wrong or is missing today, in one sentence.
4. **What was built**, in one sentence, in the product's words.

Its title names the client and the change, as a sentence that would sit in release notes: "Acme's
Depot accepts or refuses returns for the parcels it handles". A title is never a question, never
an abstract frame ("Who …", "How …", "Why …", "The problem"), and never a word the slide has not yet
introduced.

The four answers come from the ticket and the client's idea card, quoted, never invented: read the
ticket's problem statement and the roadmap card first. A fact neither source holds is asked for.

## Step 2: the term ledger

Walk the deck in order with `bin/deck-text DECK.html`, which prints its words slide by slide and press
by press, as the room meets them. Keep two lists: the terms the audience already knows, and the terms
the deck has introduced. Every other term (a system, a setting, an operation, an internal name) is a
finding where it first appears, unless the same press introduces it. An identifier in code type may
stand on a slide only after a plain sentence has said what it does.

## Step 3: the cold reader

Give a fresh agent, with no other context, the audience paragraph above and the output of `deck-text`,
and nothing else: not the code, the ticket or your intent. Ask it, for each slide:

- In one sentence, what does this slide tell you?
- Which words did you not understand?
- What would you ask the presenter?

and, for the whole deck, what each topic is about and why it was built. Then compare its answers with
what each slide is meant to say. A slide it retells wrongly, a word it lists, or a question the next
slide does not answer is a finding. Fix every finding in the deck and run the reader again on the
changed slides, with a new agent each time, until it retells every slide correctly. Report to the user
the reader's retelling of each topic's opening, beside the fixes.

The reader judges understanding, never style: the house style and the describe-never-sell rule still
decide the wording.
