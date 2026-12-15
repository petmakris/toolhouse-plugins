# dataflow — handling an event

Read this when a message from webcompanion arrives whose first line names
one of the `WEBCOMPANION_*` banners for a `dataflow` session
(`WEBCOMPANION_EVENT ...`) — every question
on a node lands here.

## `WEBCOMPANION_EVENT` (a question on a node)

1. **Parse the banner** for `sid` and `event_id`.
2. **Read the event** with `webcompanion event --sid <sid> --event-id <event_id>`, never from the
   notification body, which may be truncated: the daemon
   stores exactly `{anchor, text, images}` — `anchor` is always `node:<id>`,
   `text` is the question, `images` is `[{token, path}]` — `Read` each before
   answering.
3. **Compose the answer:**
   - Fetch the current document —
     `webcompanion.api.get_items(sid, kind="dataflow")["__flow__"]["body"]`
     — and find the node by id. Its `file`, `line`, `summary` and `note` are
     the subject.
   - `Read` the anchored file around that line. `Grep`/`Glob` for whatever the
     question pulls in beyond it.
   - Other nodes' threads —
     `webcompanion.api.get_threads(sid, kind="dataflow")`
     — are READ-ONLY background. Never write into another node's thread.
   - 2–4 sentences, naming actual methods, fields and line numbers, written to
     the style guide below. Do not modify code.
4. **Answer in that node's thread:**

   a. `Write` the answer (raw markdown) to your scratchpad as
      `dataflow-reply.md`.

   b. Run — stores the reply in the thread of the node the event names, then acks the event:
   ```bash
   webcompanion reply --sid "<sid>" --event-id "<event_id>" --title "<short headline>" --text "<scratchpad>/dataflow-reply.md"
   ```
   It exits non-zero and acks nothing when the reply was not stored: run it again, since an event
   never acked is sent three times, thirty minutes apart, and then dropped.
5. **End your turn. No terminal output.** There is nothing else to ack.

**When the answer needs a node that is not on the diagram**, you may
regenerate the document — see "Regenerating the diagram mid-session" under
"Write the document" in SKILL.md. Say in the reply what you added.

## `WEBCOMPANION_FINISHED` / `WEBCOMPANION_CANCELLED`

Terminal: *"Dataflow for `<seed>` closed."* / *"…cancelled."*

## `WEBCOMPANION_DROPPED`

Only a watcher prints this: an event went unanswered through every re-emit. Say so plainly: *"A dataflow
question went unanswered and was dropped — please re-ask it on the node."*

## Response style guide

- **Self-contained synthesis.** Each reply answers *all* questions asked on
  that node so far; the page renders only your most recent reply.
- **Short.** 2–4 sentences in most cases.
- **Code-aware.** Name the actual variables, methods and lines.
- **Cite nodes by name** when the answer lives elsewhere on the diagram.
- **Honest uncertainty.** Name exactly what you would need to know.
- **Headline title.** The `--title` of the reply: plain text,
  ≤ 6 words.
