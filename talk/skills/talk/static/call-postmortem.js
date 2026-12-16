// The call's postmortem, page side: what this page does is recorded always, with what the stage, the world and its live pages passed up
// to it, and sent in small batches to the server (POST /api/postmortem/ingest), where `talk_client.py postmortem` reads it back. The
// library is @petmakris/postmortem, which the webcompanion package carries as postmortem.global.js (window.Postmortem). Nothing
// here acts by itself: recording never throws, never waits and drops when the queue is full. The server side is `talk_postmortem.py`;
// the contract is `references/server.md`, "The postmortem".
const PM = window.Postmortem || null;
const pmRec = PM ? PM.createRecorder({capacity: 600, ids: {call: CFG.call || ""}}) : null;
let pmQueue = null;
if (PM) {
  PM.captureErrors(pmRec, {source: "call"});
  // what the embedded stage passes up (its own entries, the world's, the pages'): only from the stage's own window and origin
  PM.listen(pmRec, {origins: o => { try { return !!stageOrigin && o === stageOrigin; } catch { return false; } }, frame: () => $("stage")});
}
// Sending starts once the page has a call (and its token): the page with no call asks the server for nothing. The token is read when a batch goes.
function pmSending() {
  if (pmQueue || !PM || !CFG.token) return;
  pmQueue = PM.toServer(pmRec, {url: "/api/postmortem/ingest", flushMs: 1000, headers: {get "X-Talk-Token"() { return CFG.token || ""; }}});
}
pmSending();

// What the person pressed last: the key or button that caused a play, a pause or a seek.
let pmInput = {what: "", t: -1e9};
function pmNoteInput(what) { pmInput = {what, t: performance.now()}; }
const pmBy = () => performance.now() - pmInput.t < 700 ? pmInput.what : "";
document.addEventListener("keydown", ev => pmNoteInput("key " + (ev.key === " " ? "Space" : ev.key)), true);
document.addEventListener("click", ev => {
  const b = ev.target && ev.target.closest ? ev.target.closest("button, a, input, .w, [role=button]") : null;
  pmNoteInput("click " + (b ? (b.id ? "#" + b.id : b.className ? "." + String(b.className).split(" ")[0] : b.tagName.toLowerCase()) : ev.target && ev.target.tagName ? ev.target.tagName.toLowerCase() : "?"));
}, true);

// The answer the page means: the one in the player, else the newest.
function pmAnswer() {
  try { return current || (typeof lastAnswer === "function" ? lastAnswer() : null); } catch { return null; }
}
function pmCall(kind, data, ids) {
  if (!pmRec) return;
  try {
    const e = pmAnswer(), at = current && Number.isFinite(audio.currentTime) ? +audio.currentTime.toFixed(2) : undefined;
    pmSending();
    if (CFG.call) pmRec.setIds({call: CFG.call});
    const mine = {};
    if (e && e.n) mine.answer = e.n;
    pmRec.record("call", kind, at === undefined ? data : {...data, at}, {ids: {...mine, ...(ids || {})}});
  } catch { /* never stops the page */ }
}

// The flight recorder of the voice (call-player.js `tl`): each event of it is an entry, the voice's own words for them.
const PM_AUDIO = {"pause()": "audio.pause", "seek": "audio.seek", "src": "audio.src", "a.play": "audio.play", "a.playing": "audio.playing",
  "a.waiting": "audio.waiting", "a.stalled": "audio.stalled", "a.ended": "audio.ended", "a.emptied": "audio.emptied", "a.error": "audio.error",
  "a.abort": "audio.abort", "a.seeked": "audio.seeked", "page.visible": "page.visibility", "page.hidden": "page.visibility"};
const PM_SKIP = new Set(["a.durationchange", "a.volumechange", "a.ratechange"]);
function pmFromTl(kind, data) {
  if (!pmRec || PM_SKIP.has(kind)) return;
  const name = PM_AUDIO[kind] || "tl." + String(kind).replace(/[^\w.:/-]/g, "");
  const d = data && typeof data === "object" ? {...data} : data === null || data === undefined ? {} : {value: data};
  if (kind === "page.visible" || kind === "page.hidden") d.state = kind.slice(5);
  if (/^(pause\(\)|seek|a\.play)$/.test(kind)) { const by = pmBy(); if (by) d.input = by; else if (kind !== "seek") d.input = "none (the browser, the page itself or an automatic play)"; }
  pmCall(name, d);
}
// An answer starts when its voice plays from its beginning, ends when it ends.
let pmStarted = null;
audio.addEventListener("play", () => {
  if (!current || current.id === pmStarted) return;
  pmStarted = current.id;
  pmCall("answer.start", {entry: current.id, speech: current.speech, started_by: pmBy() || "automatic", follow: typeof follow === "boolean" ? follow : undefined});
});
audio.addEventListener("ended", () => { if (current) { pmCall("answer.end", {entry: current.id, length: Number.isFinite(audio.duration) ? +audio.duration.toFixed(2) : undefined}); pmStarted = null; } });

// What goes to the stage, and what comes back (call-stage.js `toStage` and its message handler).
const PM_STAGE_FIELDS = ["view", "n", "animate", "answer", "on", "front", "manual", "follow", "index", "theme", "lang", "zoom", "space", "arrows", "i", "choice"];
function pmBrief(m) {
  const out = {type: m.type};
  for (const k of PM_STAGE_FIELDS) if (m[k] !== undefined) out[k] = m[k];
  if (Array.isArray(m.views)) out.views = m.views.length;
  if (Array.isArray(m.list)) out.list = m.list.length;
  if (m.frames && typeof m.frames === "object") out.frames = m.frames;
  if (typeof m.text === "string") out.chars = m.text.length;
  return out;
}
const pmIds = m => ({answer: m.answer === null || m.answer === undefined || m.answer === "" ? undefined : m.answer, n: Number.isInteger(m.n) ? m.n : undefined});
function pmStageSend(msg) { if (msg && typeof msg.type === "string") pmCall("stage.send", {...pmBrief(msg), queued: typeof stageUp === "boolean" ? !stageUp : undefined}, pmIds(msg)); }
function pmStageRecv(m) { if (m && typeof m.type === "string") pmCall("stage.recv", pmBrief(m), pmIds(m)); }

// ---- no Report a problem button -----------------------------------------------------------------------------------------------------
// The page has no Report a problem button (16 December 2026): every call records always, and the session reads the log itself
// with `talk_client.py postmortem`, so a person never has to mark a moment for it.
function pmOnView() { pmSending(); }
