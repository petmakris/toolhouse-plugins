// The panel hidden, and the pill that stands for it on the stage (12 December 2026; the pill since 14 December 2026, the
// walk-control prototype's option B, in place of the 64 px living cell).
//
// A chevron in the panel's head (#hidepanel) hides the conversation so the stage has the whole window; the key \ does the same
// where nothing is being typed. The choice is kept per browser (talk.panelOff) and holds only on a page wide enough for a stage
// (stageRoom, call-stage.js): a phone-width page has no stage, so no chevron and its panel is never hidden. Nothing hides or shows
// the panel but a press.
//
// While the panel is hidden a dark pill stands at the bottom centre of the stage, above the sentence strip and never over it
// (#wpill, in the stage's first row beside the board, so it shows also on a wide page with no stage yet: Start, a note, before the
// first Send, 16 December 2026): a speech bubble that shows the conversation again, the microphone, and during a walk the
// step count with ‹ ▶ › (call-next.js). The microphone's look is the call's state, as the cell's was:
//   idle       a plain microphone: no microphone is open             listening  green, bars that follow the microphone's level
//   hearing    green, the bars, a wider glow                         thinking   a quiet blue spinner round the microphone
//   speaking   blue, a gentle wave and a ring that leaves             muted      pale amber, the microphone crossed out
//   needs      orange, a question mark: an Ask card, a toast or a warning line waits
// A press on it does what the panel's microphone does (talkPress, call-input.js). With reduced motion every state is a still pose.
// The dark hands-free cover never shows while the panel is hidden (paintHf, call-handsfree.js): it would cover the stage.
//
//   panelHidden()        the panel is hidden on this page now       setPanelHidden(off)   the press: hide or show, kept
//   cellState()          the state the microphone shows             paintCell()           called by paintPill (call.js), the toast and the note line
// The bars follow the level on animation frames only while the pill shows a listening state and the page is visible.

let panelOff = store.get("panelOff", false) === true;
const panelHidden = () => panelOff && stageRoom();
function setPanelHidden(off) {
  panelOff = !!off; store.set("panelOff", panelOff);
  if (panelHidden() && openPop) showPop(null);   // a layer of the panel goes with it
  paintAll();
  const to = panelHidden() ? $("pillchat") : $("hidepanel");   // the focus follows the control that undoes the press
  if (!to.hidden) to.focus();
}
$("hidepanel").onclick = () => setPanelHidden(true);
$("pillchat").onclick = () => setPanelHidden(false);
$("pillmic").onclick = () => { if (typeof walkOff === "function") walkOff(); talkPress(); };   // as the panel's microphone
// \ hides or shows the panel wherever nothing is being typed: the body, a button, or the empty message field.
document.addEventListener("keydown", ev => {
  if (ev.key !== "\\" || ev.ctrlKey || ev.metaKey || ev.altKey || ev.defaultPrevented || !stageRoom()) return;
  const at = document.activeElement;
  const typing = at && (at.tagName === "TEXTAREA" || at.tagName === "INPUT" || at.isContentEditable) && !(at === $("text") && !$("text").value);
  if (typing) return;
  ev.preventDefault(); setPanelHidden(!panelOff);
}, true);
if (phoneWidth.addEventListener) phoneWidth.addEventListener("change", () => paintAll());   // a window made narrow has no stage: its panel comes back, and hides again when wide

// ---- what the microphone says ---------------------------------------------------------------------------------------------------
// Something waits for the person: a question with choices, an error or a lost connection in the toast, or a warning in the line
// above the field (a trouble with its button, a microphone that gives no signal). It turns the microphone orange and opens nothing.
function cellNeeds() {
  if (typeof askOf === "function" && askOf()) return true;
  if (connText || errText) return true;
  const n = noteText();
  return !!(n && n.warn);
}
function cellState() {
  if (cellNeeds()) return "needs";
  if (live && live.muted) return "muted";
  if (recorder || (live && live.speech)) return "hearing";
  if (current && !audio.paused) return "speaking";
  if (busy || waitActive()) return "thinking";
  if (live && !live.parked && !live.suspended) return "listening";
  return "idle";
}
const MIC_TIP = {listening: "hf.s.listening", hearing: "hf.s.hearing", thinking: "hf.s.thinking", speaking: "hf.s.speaking", muted: "hf.s.muted",
                 needs: "cell.s.needs", idle: "cell.s.idle"};
function paintCell() {
  const off = panelHidden(), pill = $("wpill"), mic = $("pillmic");
  if (off) $("app").dataset.panel = "off"; else $("app").removeAttribute("data-panel");
  $("hidepanel").hidden = !stageRoom();
  if (pill.hidden === off) pill.hidden = !off;
  // a build-up in front: the pill stands at the right end of the board's bar, not over its controls (call-build.js)
  const bar = off && typeof buildFront === "function" && buildFront();
  if (pill.hasAttribute("data-bar") !== bar) { pill.toggleAttribute("data-bar", bar); sendFoot(); }
  if (!off) { micLevels.stop(); return; }
  const state = cellState(), label = t("pill.mic", {state: t(MIC_TIP[state])}), chat = t("pill.chat");
  if (mic.dataset.state !== state) mic.dataset.state = state;
  if (mic.dataset.tip !== label) { mic.dataset.tip = label; mic.setAttribute("aria-label", label); }
  const c = $("pillchat"); if (c.dataset.tip !== chat) { c.dataset.tip = chat; c.setAttribute("aria-label", chat); }
  micLevels.show(state === "listening" || state === "hearing");
}
// The stage is told how much of its foot the pill covers, on every change: shown, hidden, or wider with a walk's buttons.
function sendFoot() {
  const p = $("wpill"), w = p.offsetWidth;
  toStage({type: "stage:foot", w, h: w ? $("stagewrap").clientHeight - p.offsetTop : 0});
}
new ResizeObserver(sendFoot).observe($("wpill"));
// The bars inside a listening microphone: each follows the microphone's level (levels, call-input.js), a little apart.
const micLevels = (() => {
  let raf = 0, on = false, lvl = 0;
  const level = () => (recorder || (live && !live.muted)) ? levels[levels.length - 1] || 0 : 0;
  function frame(now) {
    raf = 0;
    if (!on || document.hidden || reduced.matches) return;
    lvl += (level() - lvl) * .35;
    const mic = $("pillmic"), t = now / 1000;
    mic.style.setProperty("--lvl", lvl.toFixed(2));
    mic.querySelectorAll(".lv i").forEach((b, i) => b.style.setProperty("--h", Math.max(0, Math.min(1, lvl * 1.6 * (.55 + .45 * Math.sin(t * 9 + i * 1.9)))).toFixed(2)));
    raf = requestAnimationFrame(frame);
  }
  const run = () => { if (on && !raf && !document.hidden && !reduced.matches) raf = requestAnimationFrame(frame); };
  document.addEventListener("visibilitychange", run);
  if (reduced.addEventListener) reduced.addEventListener("change", run);
  return {
    show(want) { on = want; if (on) run(); else this.stop(); },
    stop() { on = false; if (raf) { cancelAnimationFrame(raf); raf = 0; } $("pillmic").style.removeProperty("--lvl"); },
    running: () => !!raf,
  };
})();


// ---- full screen, from the panel's head ----------------------------------------------------------------------------------------
// 12 December 2026: on an Android tablet the browser's tab strip and address bar took about a third of the screen, and only the
// hands-free cover had a Full screen button. This one is in the panel's head on every page the browser offers it, and goes in and
// out; the browser's Back or Escape also leaves. Only a press starts it.
function paintFull() {
  const b = $("fullbtn"), inside = !!document.fullscreenElement, label = t(inside ? "hf.unfull" : "hf.full");
  const was = b.hidden;
  b.hidden = !document.fullscreenEnabled;
  b.setAttribute("aria-pressed", String(inside)); b.setAttribute("aria-label", label); b.title = label;
  if (was !== b.hidden && typeof refitChips === "function") refitChips();   // one more button in the head: the chips make room (call-dictate.js)
}
$("fullbtn").addEventListener("click", async () => {
  try {
    if (document.fullscreenElement) await document.exitFullscreen();
    else await document.documentElement.requestFullscreen({navigationUI: "hide"});
  } catch (err) { noteSend(t("hf.nofull", {why: (err && err.message) || ""}), "warn"); }
  paintFull();
});
document.addEventListener("fullscreenchange", paintFull);
paintFull();
