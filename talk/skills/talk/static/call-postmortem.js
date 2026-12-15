// The call's postmortem, page side: what this page does is recorded always, with what the stage, the world and its live pages passed up
// to it, and sent in small batches to the server (POST /api/postmortem/ingest), where `talk_client.py postmortem` reads it back. The
// library is @petmakris/postmortem, which the webcompanion package carries as postmortem.global.js (window.Postmortem). Nothing
// here acts by itself: recording never throws, never waits and drops when the queue is full. The Report a problem button (the library's
// control, in the panel's head) is the person's: it opens only when pressed and sends only on Send. The server side is `talk_postmortem.py`;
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

// ---- Report a problem -------------------------------------------------------------------------------------------------------------
// What the stage was on when the person pressed it: the answer, the frame, the audio second, the board in front.
function pmContext() {
  const e = pmAnswer(), out = {call: CFG.call};
  if (e && e.n) out.answer = e.n;
  try {
    if (typeof frontBoard === "string" && frontBoard) {
      out.stage_front = frontBoard;
      if (sent && sent.frames && sent.frames[frontBoard] !== undefined) out.frame = sent.frames[frontBoard];
    }
    out.follow = !!follow;
    if (typeof stageList !== "undefined") out.boards = stageList.map(v => String(v.name));
  } catch { /* the stage may not exist */ }
  if (current && Number.isFinite(audio.currentTime)) out.audio_at = +audio.currentTime.toFixed(2);
  out.playing = !audio.paused && !audio.ended;
  out.page = typeof PAGE_ID === "string" ? PAGE_ID : "";
  return out;
}
// The entries of the last second or so are still on their way (the stage and the world pass theirs up in short batches): send what this page
// holds, give them a moment to arrive, send again, then tell the server, so the window the session reads holds what the person saw.
async function pmSendReport({note, marker}) {
  if (pmQueue) pmQueue.flush();
  await new Promise(r => setTimeout(r, 450));
  if (pmQueue) pmQueue.flush();
  const r = await api("/api/problem", {method: "POST", headers: {"Content-Type": "application/json"}, body: JSON.stringify({note, marker})});
  if (!r.ok) {
    let why = "HTTP " + r.status;
    try { why = (await r.json()).error || why; } catch { /* keep the status */ }
    throw new Error(why);
  }
}
let pmControl = null, pmControlLang = "";
// The button is for a call: not for the page with no call yet, nor for a past note read only. Mounted again when the page's language changes.
function pmShowControl() {
  const slot = $("reportslot");
  if (!PM || !slot) return;
  const want = !!CFG.token && !CFG.readonly;
  const lang = typeof uiLang === "string" ? uiLang : "en";
  if (pmControl && (!want || lang !== pmControlLang)) { pmControl.destroy(); pmControl = null; }
  if (!want || pmControl) return;
  pmControlLang = lang;
  pmControl = PM.mountReportControl(slot, {recorder: pmRec, getContext: pmContext, onReport: pmSendReport,
    words: {button: tr("pm.button"), title: tr("pm.title"), placeholder: tr("pm.placeholder"), send: tr("pm.send"), cancel: tr("pm.cancel"),
            sending: tr("pm.sending"), sent: tr("pm.sent"), failed: tr("pm.failed", {why: "{why}"})}});
}
function pmOnView() { pmSending(); pmShowControl(); }
new MutationObserver(pmShowControl).observe(document.documentElement, {attributes: true, attributeFilter: ["lang"]});
