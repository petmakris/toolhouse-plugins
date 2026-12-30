# Talk records why the current design was chosen

Each decision is numbered and never renumbered. A decision that is replaced keeps its entry and says what replaced it.

## D-001: Words decide, never sound

What the user says counts only as transcribed words. Sound alone (noise, a cough, music, the room lifted by a phone's gain, the voice's own echo) never decides anything. This holds in three places:

1. **Sending.** A turn reaches Claude only when its transcription holds real words. An empty text, "mm-hm" or the voice's echo is dropped (`/api/listen`).
2. **Stopping the voice.** Speech over an answer leaves it playing. The answer stops only when the utterance comes back as a turn of words (`call-live.js`, `holdFor` and `sendLive`).
3. **Ending the turn.** Once the server hears words, the pause is the time since the last new word. Sound with no new words never keeps the turn open (`call-live.js`, `liveChunk`). Before the first words come back, and when the server cannot stream words, sound that lasts 200 ms stands in for them, because there is nothing else to count yet.

The user asked for this in a call on 11 December 2026 (note `nGIUOilI76lSW5yTkXSLMA`): "if we are actually interrupting the and the sending actual text to the server, not only on noise and and but only one, we have actual words that have been transcribed. And recognized."

The fix of 11 December covered places 1 and 2 and was written down only as behaviour in `references/call-page.md`, with no record of the rule itself. Place 3 stayed on sound. On 16 December a phone's microphone gain kept a live turn open for 40 seconds, until live mode was switched off by hand. Place 3 follows the rule since then. A change to how the page listens is checked against all three places.

## D-002: The page is in English; Greek is only a language to speak

Talk's pages and the stage show their own words in English only. The "Language I speak" setting (English, Greek or Detect) sets how speech is transcribed and spoken, and nothing else: it never changes a button, a label or a tooltip. Answers keep their own language.

Until 16 December 2026 the same setting also switched every label of the page and the stage to Greek, and Detect followed the latest answer's language. A Greek transcription then turned the page Greek while the answers stayed English. On 16 December 2026 the user asked why the interface supports more than one language, said it was concerning, and chose "Yes, English only". The Greek word tables, the `stage:lang` message and the stage's relabelling went with it. A new word of the page goes into the one English table in `call-i18n.js` (the stage's in `words.js`), never a second language.


## D-003: The stage owns the step of a build-up, and the voice follows it

A build-up on the stage (`[[show buildup: ...]]`) is stepped by the reader, never by the voice. The stage's editor holds one controller, and every press, key and message goes into it, in a call and on a stage alone. The call page follows the stage's `stage:build` messages: when a reason opens to be read aloud it asks `POST /api/build-part` for that step's entry and plays it while the stage is still at that reason; on any other phase it pauses that voice. Nothing moves the board by itself: the end of a step's voice, autoplay, the queue, a long pause and a seek never step it, and a question pauses it until the reader goes on.

Until 16 December 2026 a build-up was a stepped board like any other: an answer walked it frame by frame with its voice, each step a short folded diff swapped in at once. The user rejected that ("this is nothing different than the diff view of the GitHub") and approved an editor that shows whole files and waits on each reason until the reader continues ("I need to allow playback only when I'm ready"). On the same day the user picked the bar under the code for the steps and the controls (plan `buedit`, decision card of `buedit-1-research`). The design is the plan's `build.md`, sections 3 and 4.

A step's entry is an ordinary answer made from the spec's own sentences, with no Claude turn. The next step's entry is made ahead for its voice and carries `ahead` until the reader reaches it: the conversation shows a step only from then, at the place where it was reached, and a step never takes a question as its own. A change to how the page plays, queues or follows answers is checked against a build-up in front.


## D-004: A session has one model, picked on the Start page

The Start page offers the Claude models of the `talk_models` setting as toggle buttons, and the session's front desk and work run on the one picked. The models are named by the CLI's aliases, so no version is written in Talk. The choice is the only thing that decides the front desk's model: there is no separate front desk model setting, which would let one conversation run on two models. A `/talk` session keeps its own model. Decided on 24 December 2026.


## D-005: Claude is the only answerer

A turn in Talk is answered by Claude: the session that listens, or the Claude that Talk runs for the note. Decided on 25 December 2026: the persona answerer, a named service that answered a note in Claude's place, is removed, because the service of the only persona was retired and nothing uses the feature. The setting `talk_personas`, its routes and its Start page choice went with it. In a meeting Talk answers to the name "Claude". A stored note that carries persona fields opens as any note: the fields are not read.


## D-006: Conversation or Dictation is a setting the person picks

Settings > Listening > Mode has two choices, Conversation and Dictation, kept in the browser (`talk.listenMode`). In Conversation the three ways a turn ends apply (Send on pause, Stop on pause, Manual). In Dictation the microphone is one recording ended by Done, its words go to the field, and nothing is sent by itself. With nothing kept the mode is Conversation. A press changes the page in place.

The page never reads the mode from the note's `kind`. Until 0.4.57 it did: a note made from the page has kind `dictated` until its first full answer, the page read that once at load, and so every new session hid the rows of how a turn ends until a reload. Decided on 28 December 2026, in the owner's words: "It should be a user preference, not something automatic."

The note's `kind` (`dictated`, `refined`, `talked`) stays what it was: the record of how far a note got, which sorts the Sessions and Notes tabs and picks the words of a past note's page.


## D-007: A part no sentence names is on the board before the voice leaves it

On a board stepped by its sentences, a part that no sentence names comes in, not lit, with the last sentence that brings anything in or points at that board. Until 0.4.58 it came in only with the rest frame, which the call page shows 1.5 s after the answer ends or 30 s into a pause, so a flowchart's outcome stayed a dashed ghost, with its arrows and their labels, while the answer was said. Decided on 29 December 2026, from the owner's report of a broken flowchart: every node is revealed when the answer's sentences name it or, failing that, by the end of the answer. The `board:` line still names each such part, so the author can say its words where it belongs.


## D-008: A paused answer keeps its line in the slim row, with Play

While an answer plays, the slim row under the conversation is its line, with the player's button. Paused part way, the line stays and says Paused, and the same button plays on. The line goes when the answer ends, or when the user types into the field. Until 0.4.61 a pause gave the row back to the field and the microphone, and the only way on was the Tools menu. Decided on 29 December 2026, from the owner's report: "if I pause the playback, sometimes the resume button hides, and I don't know how to resume playback".

## D-009: The strip under the stage is off unless switched on

The sentence being said is lit in the conversation; the strip that repeats it under a board ("Subtitles under the stage" in Settings) is off until the person switches it on, kept as `talk.subtitles.on`. An earlier saved choice under `talk.subtitles` no longer counts. Decided on 29 December 2026, in the owner's words: "the strip on the bottom of the stage, I mean, I don't think I need that. It's too much."

## D-010: the message field never leaves the row while an answer plays or is paused (30 December 2026)

Play or Pause sits first inside the field, then the plus, and the field's placeholder says "Claude is speaking", "Paused" or "Ready to play". Until then a paused answer's line covered the field, and the only way to type was a tap on that line, which nobody could find ("When paused, how the heck I am supposed to type a prompt?").

## D-011: nothing starts talking by itself when the person comes back (30 December 2026)

An answer or narration part that arrives while the tab is hidden waits in the player with "Ready to play", as one does in a page just opened; Play starts it. Hands-free is the exception, since its screen may be off. Until then a tab seen again started talking at once ("why do you want to make it automatic?").
