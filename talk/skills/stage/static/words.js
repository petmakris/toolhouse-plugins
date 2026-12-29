// The stage's own words, in English only, as the call page's (16 December 2026). A board's own content (a table, a
// diagram's labels) is never touched here: only the words the stage itself adds around it.
//
//   w("key", {name: value})   the words for `key` in the language now; {name} is filled in. A key with a count has
//                             .one and .other forms: wn("steps", 3) is "3 steps".
//
// test_stage_words.py checks that every key the stage's code uses is in the table.
export const WORDS = {
  en: {
    "back.voice": "Back to the voice",
    "board.prev": "Previous board", "board.next": "Next board", "board.all": "All boards", "boards": "Boards", "stage.label": "Stage",
    "board.pos": "Board {i} of {n}", "board.count": "{n} boards", "board.all.aria": "{pos}, all boards", "board.changed": ", one changed",
    "stop.group": "The answer asks",
    "empty.title": "The stage is empty", "empty.line": "When Claude shows code, a diagram, a table or a page, it appears here.",
    "kind.code": "Code", "kind.diagram": "Diagram", "kind.table": "Table", "kind.page": "Page",
    "fail.title": "The stage did not load", "fail.line": "Could not load the stage: {why}.", "retry": "Try again",
    "step.prev": "Previous step", "step.next": "Next step", "step.all": "All shown", "step.all.again": "All shown. Start the steps again",
    "step.of": "Step {n} of {total}", "steps.one": "{n} step", "steps.other": "{n} steps", "step.then.next": "{label}. Next step",
    "copy": "Copy", "copied": "Copied", "copy.failed": "Copy failed", "wrap": "Wrap lines", "open": "Open ↗", "close": "Close",
    "ask.about": "Ask about this", "play.here": "Play from here", "play.none": "No answer says this step",
    "points.title": "Key points", "points.cap": "Answer {n}", "points.earlier": "Earlier",
    "points.count.one": "{n} key point", "points.count.other": "{n} key points", "updated.aria": "{title}, updated",
    "say.hint": "Answer in the text field, or press Talk.",
    "rev.at": "at {rev}", "rev.since": "since {rev}",
    "from.answer": " · from answer {n}", "repairs.one": " · {n} repair", "repairs.other": " · {n} repairs",
    "ago.now": "Updated just now", "ago.min": "Updated {n} min ago", "ago.hour.one": "Updated {n} hour ago", "ago.hour.other": "Updated {n} hours ago",
    "ago.day": "Updated {n} d ago",
    "meta.table.one": "Table · {n} row", "meta.table.other": "Table · {n} rows",
    "meta.points.one": "{n} key point from this call", "meta.points.other": "{n} key points from this call",
    "meta.text.one": "Text · {n} word", "meta.text.other": "Text · {n} words",
    "meta.parts.one": "{n} part", "meta.parts.other": "{n} parts",
    "note.highlight": "Highlighting did not load, so this is plain text.", "note.map": "The map could not be made safe to show, so it is not shown.", "note.buildup": "The build-up could not be drawn: its drawing code did not load.",
    "note.scene": "The scene could not be made safe to show, so it is not shown.", "note.table": "The table formatter did not load, so this is the plain text.",
    "note.mermaid": "The stage no longer draws Mermaid, so this is the diagram's source.",
    "file.wait": "Waiting for {path}", "file.gone": "{path} is no longer there. The file was moved or deleted after this board was shown.", "file.fail": "{path} could not be read ({why}).",
    // a table that scrolls
    "rows.more.one": "{n} more row", "rows.more.other": "{n} more rows", "row.n": "row {n}", "not.said": "Not said in the voice.",
    // the build-up editor (editor-board.js): the words webcompanion's BuildupEditor asks for, as bu.<its key>
    "bu.play": "Step {n}", "bu.again": "Again", "bu.continue": "Continue", "bu.pause": "Pause", "bu.resume": "Resume",
    "bu.back": "Back one move (←)", "bu.next": "Next move (→)", "bu.replay": "Replay this step",
    "bu.step": "Step {n}", "bu.stepOf": "Step {n} of {total}", "bu.steps": "Steps",
    "bu.hint": "Space or Continue to see the code", "bu.hint.nospace": "Continue to see the code",
    "bu.close": "Press it or Escape to close", "bu.waits": "The reason waits for you", "bu.paused": "Paused",
    "bu.reread": "Read the whole reason again", "bu.upNext": "Next: step {n}", "bu.upNext.named": "Next: step {n}, {name}",
    "bu.stopAt": "Stop at", "bu.eachReason": "each reason", "bu.everyMove": "every move", "bu.speed": "How fast the code is typed", "bu.instant": "Instant", "bu.instantTitle": "No animation: each move lands at once",
    "bu.was": "was", "bu.more.one": "… {n} more line", "bu.more.other": "… {n} more lines",
    "bu.folded.one": "… {n} line", "bu.folded.other": "… {n} lines", "bu.ref": "old code",
    "bu.removed": "removed", "bu.earlier": "step {n}", "bu.notYet": "not defined yet: step {n}",
    "bu.where": "lines {a}–{b} of {n}", "bu.minimap": "The whole file: press to go there",
    "bu.same.one": "The same in {n} more file", "bu.same.other": "The same in {n} more files",
    "bu.add.one": "Add {n} line", "bu.add.other": "Add {n} lines",
    "bu.remove.one": "Remove {n} line", "bu.remove.other": "Remove {n} lines",
    "bu.change.one": "Change line {at}", "bu.change.other": "Change {n} lines",
    "bu.replace.one": "Replace {take} line", "bu.replace.other": "Replace {take} lines",
    "bu.addAt.one": "add {n} line at line {at} of {file}", "bu.addAt.other": "add {n} lines at line {at} of {file}",
    "bu.removeAt.one": "remove {n} line at line {at} of {file}", "bu.removeAt.other": "remove {n} lines at line {at} of {file}",
    "bu.changeAt.one": "change line {at} of {file}", "bu.changeAt.other": "change {n} lines at line {at} of {file}",
    "bu.replaceAt.one": "replace {take} line with {n} at line {at} of {file}",
    "bu.replaceAt.other": "replace {take} lines with {n} at line {at} of {file}",
    "bu.nextMove": "Next: {what}",
    "bu.lines.one": "{n} changed line", "bu.lines.other": "{n} changed lines",
    "bu.files.one": "{n} file", "bu.files.other": "{n} files",
    "bu.end": "{lines} in {files}, each in one step: {parts}.",
    "bu.end.shown": "{n} shown", "bu.end.folded": "{n} folded", "bu.end.same": "{n} the same edit again", "bu.end.rest": "{n} at the end",
    "bu.end.proposed": "They add up to the proposed files. This check did not run the code.",
    // the lanes
    "gap.none": "No step here", "who.key": "Who is who", "follow.actor": "Follow {name}",
    "phase.fold": "Fold this phase", "phase.open": "Open this phase", "phase.steps": "steps {a}–{b}",
    "group.fold": "Fold this {kind}", "group.open": "Open this {kind}", "group.folded": "{steps} folded · open",
    "lanes.fail": "This diagram could not be drawn.",
    "seq.call": "Step {n}: {from} to {to}, {label}", "seq.self": "Step {n}: {from} to itself, {label}",
    "seq.reply": "Step {n}: {from} replies to {to}, {label}", "seq.band": "Step {n}: stretch, {label}",
    "kind.reply": "reply", "kind.own": "own call", "kind.stretch": "stretch", "kind.call": "call",
    "pop.itself": "to itself", "pop.answers": "Answers", "pop.answered": "Answered by", "pop.note": "Note", "pop.only": "only when {cond}",
    "pop.link": "step {n}: {label}",
    "cmp.which": "Which flow", "cmp.before": "Before", "cmp.after": "After",
    "mark.same": "the same", "mark.changed": "changed", "mark.added": "new", "mark.removed": "removed", "mark.moved": "moved",
    // the reading lists of the drawn boards (map, graph, bars): what a screen reader says of a drawing
    "read.arrows": "Arrows", "read.values": "Values",
    "read.edge": "{from} goes to {to}", "read.edge.label": "{from}, {label}, goes to {to}", "read.dashed": ", dashed",
    "read.link": "{from} is joined to {to}", "read.link.label": "{from}, {label}, is joined to {to}",
    "read.state.new": "{label} is new", "read.state.ghost": "{label} stays, no longer reached", "read.state.struck": "{label} is removed",
    "read.bar": "{label}: {value}", "read.bar.note": "{label}: {value}, {note}", "read.threshold": "{label}, the line: {value}",
    // the attention layer (attention.js): a find, and the person's score round a board
    "att.yourturn": "Your turn", "att.tap": "Tap the part on the board.", "att.hint": "Hint", "att.giveup": "Give up",
    "att.gotit": "Found it +1", "att.notit": "{name} is not it",
    "att.seen": "{n} of {m} parts seen here", "att.deep": "Deepest level {l} of {d}", "att.found": "{n} of {k} found",
  },
};

export function w(key, vars) {
  const s = WORDS.en[key] ?? key;
  return vars ? s.replace(/\{(\w+)\}/g, (_, k) => String(vars[k] ?? "")) : s;
}
// A count: the key's .one for 1, else .other; {n} is the count.
export const wn = (key, n, vars) => w(key + (n === 1 ? ".one" : ".other"), { n, ...(vars || {}) });
