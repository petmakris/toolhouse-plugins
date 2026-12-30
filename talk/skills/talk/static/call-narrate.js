// Narrating prepared content: a deck the session set going (`talk_client.py narrate`) is read part by part, one answer per
// slide, each answer carrying a `narrate` mark and a `deck` cue at the start of every step. The page plays these answers
// like any other (the voice, the lit word, Space and the player's pause, seeking), and the stage follows the cues
// (call-stage.js: stateAt, syncStage). What this file adds is what the server cannot see: it tells the server a part
// began to play (the server then makes the next one, so at most one part waits unplayed), that the last part ended,
// and it shows the strip with Stop and the step buttons. A narration never starts on the page by itself: it is
// started by the session's command, and the page plays it as it plays any new answer (when autoplay is on).
// `view.narration` is {id, title, parts, built} while a narration plays, else null; an answer of a narration that
// is over (stopped, or ended) is never played by itself (narrationOver, used by call-player.js).
function narrationOver(e) {
  return !!(e && e.narrate && !(view.narration && view.narration.id === e.narrate.id));
}
const narrAsked = new Set();   // the parts this page has said began to play
function narrPost(body) {
  return api("/api/narrate", {method: "POST", headers: {"Content-Type": "application/json"}, body: JSON.stringify(body)}).catch(() => {});
}
audio.addEventListener("play", () => {
  const e = current;
  if (!e || !e.narrate || narrAsked.has(e.id) || narrationOver(e)) return;
  narrAsked.add(e.id);
  narrPost({ahead: e.id});
});
audio.addEventListener("ended", () => {
  const e = current;
  if (e && e.narrate && e.narrate.last && !narrationOver(e)) narrPost({stop: true, why: "the narration ended"});
  // A part played to its end goes on with the part after it, in the narration's order, whatever waits in the queue: a part
  // that came while the reader was further on would else play next, and going back to part 4 jumped to part 6 after it
  // (29 December 2026). When the next part is not made yet, the server makes it and it plays when it comes.
  if (e && e.narrate && !e.narrate.last && !narrationOver(e)) {
    const parts = view.entries.filter(x => x.who === "claude" && x.narrate && x.narrate.id === e.narrate.id);
    const next = parts[parts.findIndex(x => x.id === e.id) + 1];
    const ownPart = queued && queued.narrate && queued.narrate.id === e.narrate.id;   // another answer in the queue (a question's) keeps its place
    if (next && playable(next)) queued = next; else if (ownPart) queued = null;
  }
});

// The steps of the narration made so far, in order: {e, cue, t}, t the second the step's first word starts.
function narrSteps() {
  const n = view.narration;
  if (!n) return [];
  const out = [];
  for (const e of view.entries) {
    if (e.who !== "claude" || !e.narrate || e.narrate.id !== n.id) continue;
    for (const cue of e.cues || []) {
      if (cue.kind !== "deck") continue;
      const w = (e.words || []).find(x => x[0] >= cue.at);
      out.push({e, cue, t: w ? w[2] : 0});
    }
  }
  return out;
}
// The step being said: the last whose first word has started.
function narrNow(steps) {
  if (!current || !current.narrate) return -1;
  const at = audio.currentTime || 0;
  let k = -1;
  steps.forEach((s, i) => { if (s.e.id === current.id && s.t <= at + 0.05) k = i; });
  return k >= 0 ? k : steps.findIndex(s => s.e.id === current.id);
}
function narrGo(step) {
  if (!step) return;
  readerPlays(step.e);
  playFrom(step.e, step.t, true);
}
function narrBack() {
  const steps = narrSteps(), k = narrNow(steps);
  if (k < 0) return;
  narrGo((audio.currentTime || 0) - steps[k].t > 2 || k === 0 ? steps[k] : steps[k - 1]);
}
function narrNext() {
  const steps = narrSteps(), k = narrNow(steps);
  if (k >= 0 && k + 1 < steps.length) narrGo(steps[k + 1]);
}
// The next part: the first step of the part after the one being said. A part not made yet is reached by ending this one, since a
// part's end plays the part after it as soon as it is there.
function narrNextPart() {
  const steps = narrSteps(), k = narrNow(steps);
  if (k < 0) return;
  const i = steps.findIndex((s, j) => j > k && s.e.id !== steps[k].e.id);
  if (i >= 0) { narrGo(steps[i]); return; }
  if (current && current.narrate && !current.narrate.last && isFinite(audio.duration)) { audio.currentTime = audio.duration; audio.play().catch(() => {}); }
}
// During a narration, "next", "skip" or "go on" typed or sent is the strip's work, never a turn: a turn stops the narration
// (30 December 2026: "Next" typed to move on stopped it and woke the session).
const NARR_WORDS = {"next": "next", "next part": "next", "next one": "next", "skip": "next", "skip it": "next", "skip this": "next",
  "επόμενο": "next", "go on": "on", "continue": "on", "carry on": "on", "keep going": "on", "resume": "on", "play": "on", "συνέχισε": "on"};
document.addEventListener("talk:send", ev => {
  if (!view.narration || view.ended) return;
  const words = String(ev.detail && ev.detail.text || "").toLowerCase().match(/[\p{L}\p{N}]+/gu) || [];
  while (words.length && COURTESY_WORDS.has(words[0])) words.shift();
  while (words.length && COURTESY_WORDS.has(words[words.length - 1])) words.pop();
  const cmd = NARR_WORDS[words.join(" ")];
  if (!cmd) return;
  ev.preventDefault();
  $("text").value = ""; spoken = false; fitText();
  if (cmd === "next") narrNextPart();
  else if (current && current.narrate && audio.paused) audio.play().catch(() => {});
  paintAll();
});
function narrStop() {
  narrPost({stop: true, why: "stopped on the page"});
  view.narration = null;   // the strip goes at once; the next poll says the same
  queued = null;
  if (current && current.narrate && !audio.paused) audio.pause();
  paintAll();
}
let narrBox = null;
function paintNarrate() {
  const n = view.narration;
  if (!n) { if (narrBox) narrBox.hidden = true; return; }
  if (!narrBox) {
    narrBox = document.createElement("div");
    narrBox.className = "narr"; narrBox.id = "narr"; narrBox.setAttribute("role", "group");
    narrBox.innerHTML = '<div class="nl"><span class="nt"></span><span class="np"></span></div>' +
      '<button type="button" id="narrback"></button><button type="button" id="narrnext"></button><button type="button" id="narrstop"></button>';
    $("pill").parentNode.insertBefore(narrBox, $("pill"));
    $("narrback").onclick = narrBack; $("narrnext").onclick = narrNext; $("narrstop").onclick = narrStop;
  }
  narrBox.hidden = false;
  narrBox.setAttribute("aria-label", t("narr.name"));
  const part = current && current.narrate && current.narrate.id === n.id ? current.narrate.seq + 1 : Math.max(1, n.built);
  narrBox.querySelector(".nt").textContent = t("narr.title", {title: n.title});
  narrBox.querySelector(".np").textContent = t("narr.part", {n: part, parts: n.parts});
  const steps = narrSteps(), k = narrNow(steps);
  $("narrback").textContent = "◀"; $("narrback").setAttribute("aria-label", t("narr.back")); $("narrback").disabled = k < 0;
  $("narrnext").textContent = "▶"; $("narrnext").setAttribute("aria-label", t("narr.next")); $("narrnext").disabled = k < 0 || k + 1 >= steps.length;
  $("narrstop").textContent = t("narr.stop");
}
