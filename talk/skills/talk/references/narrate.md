# Narrating a deck

Read this before starting a narration.

To have the stage narrate a deck on its own ("read me the deck", "let me hear the presentation"), use the call you have open, started with `--code` on the deck's folder (a call opened without it cannot show the deck: open one):

    uv run -q --script "$SKILL_DIR/talk_client.py" narrate --call=<id> path/to/deck.html [--from N]
    uv run -q --script "$SKILL_DIR/talk_client.py" narrate --call=<id> --stop

The deck is one built with the slides skill (`pages:slides`, framework 3.10.0 or later). The command reads it with the pages plugin's reader (`pages-run slides.reader`, which `talk_client.py` runs; it needs the pages plugin) and hands the steps to the call, which plays them through to the end with no further turn: the stage shows each slide in present mode at the step being said, the voice reads that step's caption with its words lit, and the next step follows when the sentence ends, so the pause is the voice's own. Nothing wakes this session while it plays, and you do not answer for it. The user pauses with Space or the player's pause, steps back and forward with the strip's buttons, and ends it with Stop, by speaking to the call, or with `--stop`. "next", "skip" or "go on" typed or sent during a narration is acted on by the page (the next part, or play on) and is never a turn, so it neither stops the narration nor reaches the session.

- A slide with captions (`.say`, the slides skill's "Captions") is read from its captions. A slide with none is read from its title and, at each step, the heading or first sentence of what the step adds; a step that adds no words is shown with the next one that speaks. A deck from before framework 3.10.0 has no step API: the stage shows it but does not move it, and the command reports nothing wrong, so refresh the deck with `framework/inline.py` first.
- The call goes on when the session that started the narration ends: the server makes each part, and a question asked meanwhile stops the narration and is answered by Talk once no doorbell is armed (`references/server.md`, "A session that has gone").
- A page opened after the narration began never starts talking by itself: the first part no page has heard yet waits in the player, and the slim row says "Ready to play" with Play.
- A reload offers the part the tab was in, paused at its second (kept in the tab's session storage). A narration under way goes on under the next server when Talk restarts.
- The command only starts the narration. The call page plays it as it plays any new answer, so a page that is hidden or has autoplay off waits until the user presses play.
- Each slide is one answer in the conversation. The next slide's answer is made when the page begins to play the one before.
- Content other than a deck is narrated the same way: the call takes `{slide, step, text}` items on `POST /api/narrate` (`references/server.md`).

