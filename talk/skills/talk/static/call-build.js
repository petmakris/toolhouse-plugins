// A build-up on the stage: the call page's half (17 December 2026, plan buedit; the design is build.md, section 3).
//
// The stage owns the step. Its editor holds one controller, and every change of phase is said to this page as
//   {type:'stage:build', view, step, steps, phase, say, file}   phase: before, reason, code, held, paused, done; file: the
//                                                         file in front of the editor; {view: null} when another board is in front
// The page follows with the voice and owns the keys:
//   - A reason opened to be read aloud (phase `reason`, `say` true) asks POST /api/build-part {view, step}: the server answers with
//     the step's entry (made from the spec's own `why` and `then`, with no Claude turn) and makes the next one ahead. The entry is
//     played when it is here, if the stage is still at that reason. The reason never waits for the voice.
//   - Every other phase pauses the voice of a step. Nothing after a reason starts by itself: autoplay and the queue never start an
//     entry with `build` (maybeAutoplay, startQueued), and for such an entry the page sends the stage no frame, rest, state or
//     answer, so its end, a long pause and a seek never move the board (call-stage.js).
//   - The word being said is sent as {type:'stage:build-word', view, step, at, len}, a place in the entry's text, which is the
//     reason's text (`why`, a space, `then`). highlight() in call-shell.js calls buildWord.
//   - While a build-up is in front, Space is the board's main button and ← → one move back and forward ({type:'stage:build-do', view, do}),
//     sent by this page (mediaKey asks buildKey first); with Manual and Hold Space, Space stays the microphone's. A spoken or typed
//     "go on" or "continue" is `main` (runCommand, call-live.js). stage:steer carries `build`.
//   - A question (the first character typed, a recording started, speech heard in live mode) sends `pause`, stops the voice, and
//     the turn carries {view, step, phase, file} (buildOnScreen), which the server turns into "On screen: build-up T, step 3
//     of 5, its reason open, file a/b.py".
//   - The walk's controls are not drawn and the message field keeps its place while the voice speaks (paintNext, paintDrawer).
//     With the conversation hidden the pill stands at the right end of the board's bar (`data-bar` on #wpill, paintCell).
//
//   buildFront()          a build-up is in front of this page's stage
//   onStageBuild(m)       a stage:build message (call-stage.js hands it here)
//   buildDo(what, step)   a press of the board, sent to the stage
//   buildKey(key)         Space, ← or →: true taken, false left alone (a button's own Space), null not a build-up's key
//   buildAsk()            a question begins: the board pauses, the voice stops
//   buildOnScreen()       {view, step, phase, file} for the turn being sent, or null
//   buildWord(e, k)       word k of entry e is being said
//   paintBuild()          from paintAll: plays a step's entry that has arrived

let build = null;        // the stage's latest stage:build with a view: {view, step, steps, phase, say, file}; null with none in front
let buildWant = null;    // the step whose entry plays when it is here: {view, step, id}; id null until the server answered
let buildLit = "";       // the word last sent to the board: "<entry>:<k>"

const buildFront = () => !!(build && build.view && CFG.stageUrl);
const isBuildEntry = (e) => !!(e && e.build);

function onStageBuild(m) {
  const was = buildFront();
  build = m && m.view ? {view: String(m.view), step: Number(m.step) || 0, steps: Number(m.steps) || 0, phase: String(m.phase || ""),
                         say: m.say === true, file: typeof m.file === "string" ? m.file : ""} : null;
  if (build && build.phase === "reason" && build.say) buildFetch(build.view, build.step);
  else { buildWant = null; buildQuiet(); }
  if (buildFront() !== was) paintAll();
  else if (typeof sendSteer === "function") sendSteer();
}
// The step's voice stops: any phase but a reason read aloud, a question, another board in front.
function buildQuiet() {
  if (current && isBuildEntry(current) && !audio.paused) audio.pause();
}
// Ask the server for a step's entry; it is played when it is here and the stage is still at its reason.
async function buildFetch(view, step) {
  if (buildWant && buildWant.view === view && buildWant.step === step) return;
  const want = buildWant = {view, step, id: null};
  if (current && isBuildEntry(current) && !(current.build.view === view && current.build.step === step) && !audio.paused) audio.pause();
  let body = null;
  try {
    const r = await api("/api/build-part", {method: "POST", headers: {"Content-Type": "application/json"}, body: JSON.stringify({view, step})});
    body = await r.json();
  } catch { body = null; }
  if (buildWant !== want) return;   // the stage moved on meanwhile: Continue, another step, a question
  const id = body && body.entry && Number.isInteger(body.entry.id) ? body.entry.id : null;
  if (id === null) { buildWant = null; return; }
  want.id = id;
  if (typeof pmCall === "function") pmCall("build.part", {view, step, entry: id});
  if (wake) wake();   // the entry is in the next poll
  paintBuild();
}
// From paintAll: the entry the stage waits on has come and can be played.
function paintBuild() {
  const w = buildWant;
  if (!w || w.id === null) return;
  if (!build || build.view !== w.view || build.step !== w.step || build.phase !== "reason") { buildWant = null; return; }
  const e = (view.entries || []).find(x => x.id === w.id);
  if (!e || !playable(e)) return;
  buildWant = null;
  playFrom(e, 0);
}
function buildDo(what, step) {
  if (!buildFront()) return false;
  toStage({type: "stage:build-do", view: build.view, do: what, ...(step !== undefined ? {step} : {})});
  return true;
}
// A button the keyboard put the focus on (Tab) keeps its own Space; one pressed with the pointer gave it up, or keeps it only by chance.
function keyboardFocus(el) {
  try { return !!el && el.tagName === "BUTTON" && el.matches(":focus-visible"); } catch { return false; }
}
function buildKey(key) {
  if (!buildFront() || openPop) return null;
  if (key === " ") {
    if (typeof holdsSpace === "function" && holdsSpace()) return null;   // Manual with Hold Space: Space is the microphone's
    if (recorder) return null;
    if (keyboardFocus(document.activeElement)) return false;
    return buildDo("main");
  }
  if (key === "ArrowLeft") return buildDo("moveBack");   // the arrows walk the change one move at a time
  if (key === "ArrowRight") return buildDo("moveNext");
  return null;
}
function buildAsk() {
  if (!buildFront()) return;
  buildDo("pause");
  buildWant = null;
  buildQuiet();
}
function buildOnScreen() {
  if (!buildFront()) return null;
  return {view: build.view, step: build.step, ...(build.phase ? {phase: build.phase} : {}), ...(build.file ? {file: build.file} : {})};
}
function buildWord(e, k) {
  if (!isBuildEntry(e) || !build || build.view !== e.build.view || build.step !== e.build.step) return;
  const sig = k < 0 ? "" : e.id + ":" + k;
  if (sig === buildLit || k < 0 || !e.words || !e.words[k]) return;
  buildLit = sig;
  const w = e.words[k], a = buildPlace(e, w[0]), z = buildPlace(e, w[1] - 1) + 1;
  toStage({type: "stage:build-word", view: e.build.view, step: e.build.step, at: a, len: z - a});
}
// A place in the step's shown text (no backticks) as a place in the reason the board shows (build.at, shown_places in talk.py).
function buildPlace(e, k) {
  let shift = 0;
  for (const [s, d] of e.build.at || []) { if (s > k) break; shift = d; }
  return k + shift;
}
// The first character typed is a question begun.
$("text").addEventListener("input", () => { if ($("text").value.length === 1) buildAsk(); });
// "go on" or "continue" typed or sent while a build-up is in front is the board's main button, never a turn (COMMANDS in talk.py
// says the same of the spoken words; runCommand in call-live.js acts on them).
const BUILD_GO_ON = new Set(["go on", "continue", "carry on", "keep going", "resume"]);
document.addEventListener("talk:send", ev => {
  const words = String(ev.detail && ev.detail.text || "").toLowerCase().replace(/[^\p{L}\p{N}\s]/gu, " ").split(/\s+/).filter(Boolean).join(" ");
  if (!buildFront() || !BUILD_GO_ON.has(words)) return;
  ev.preventDefault();
  $("text").value = ""; spoken = false; fitText();
  buildDo("main");
  paintAll();
});
