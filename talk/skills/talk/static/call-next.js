// The walk's controls (14 December 2026, the walk-control prototype's option B, in place of the big blue Next button).
//
// An answer that is one step of a walk carries `walk` (the server sets it from [[walk]]). While the call's latest answer is a step
// of a walk (and the user has said nothing since but "next"), a slim row stands above the message field (#walkrow): the step dots,
// the step on view wide, then three round buttons, 30 px (44 px for a finger):
//   ‹  plays the step before the one on view again. It is a replay of that answer, not a turn.
//   ▶  plays on: once a step has been said to its end, about two seconds later the page sends "next" as the user's turn, exactly as
//      › does (an older step replayed is followed by the step after it). The button turns into ❚❚ while it is on. It is per page
//      and off at load, so a page never acts on its own: only a press turns it on. Words typed in the message field, a press on
//      the microphone, or any turn of the user's that is not "next" turn it off.
//   ›  sends "next" as Send does, marked `via: "button"`; while an older step is on view it plays the step after it instead.
// The count is the number of walk answers in the call so far: Talk knows no walk's total, so the dots are the steps so far and
// one open dot for the step to come. While the conversation is hidden the same three buttons and the count are in the pill on the
// stage (#wpill, call-cell.js), beside the microphone. The → key is the voice's, as before.
//
//   walkOn()      the latest walk step when the walk is what the call is in; else null
//   walkAt()      {steps, k, n}: the call's walk answers, the one on view (1-based) and how many
//   paintNext()   paints the row and the pill's walk part (from paintPill, call.js)
//   walkOff()     auto-play off, and its timer cleared

const AUTO_GAP_MS = 2000;      // the pause between a step's end and the "next" that auto-play sends
let walkAuto = false;          // ▶ is on: per page, off at load
let autoTimer = 0;
let youSeen = null;            // the user's newest turn when the page last looked: a new one that is not "next" turns auto-play off
const walkHeard = new Set();   // walk answers this page has played to their end
const isNext = s => /^\s*next[.!]?\s*$/i.test(String(s || ""));

function walkLastTurn() {
  if (!Array.isArray(view.entries)) return null;
  return [...view.entries].reverse().find(e => (e.who === "you" && !e.withdrawn) || (e.who === "claude" && !e.superseded)) || null;
}
const walkSteps = () => (view.entries || []).filter(e => e.who === "claude" && e.walk && !e.superseded);
function walkOn() {
  if (CFG.readonly || view.ended || !Array.isArray(view.entries)) return null;
  const at = view.entries.findLastIndex(e => e.who === "claude" && !e.superseded);
  const last = at < 0 ? null : view.entries[at];
  if (!last || !last.walk) return null;
  // after it only "next" from the user (a press, or auto-play): the walk is waiting for its next step
  if (view.entries.slice(at + 1).some(e => e.who === "you" && !e.withdrawn && !isNext(e.text))) return null;
  return last;
}
function walkAt() {
  const steps = walkSteps(), n = steps.length;
  const i = current ? steps.findIndex(e => e.id === current.id) : -1;
  return {steps, n, k: i >= 0 ? i + 1 : n};
}
// The latest step, once heard (said to its end, paused by the user, or never set to play by itself), with nothing else under way.
function nextStep() {
  const last = walkLastTurn();
  if (!last || last.who !== "claude" || !last.walk || !walkOn()) return null;
  if (last.speech === "pending") return null;                                  // its voice is still being made: it will play
  if (current && !audio.paused && !audio.ended) return null;                   // an answer is being said
  if ([queued && queued.id, deferred && deferred.id, hiddenHeld].includes(last.id)) return null;   // it waits its turn to play
  return last;
}
const turnOnWay = () => !!(sendingText || busy || recorder || waitActive() || view.working);
const ownWords = () => !!($("text").value.trim() || heardComing());   // words of the user's own are being made
// › can send "next": the latest answer is a step of the walk, the user's last turn is behind it, and nothing is on its way.
function nextSendable() {
  const last = walkLastTurn();
  return !!(last && last.who === "claude" && last.walk && walkOn() && !turnOnWay() && !ownWords());
}
function nextShows() { return !!nextStep() && !turnOnWay() && !ownWords(); }

function sendNext() { if (nextSendable()) sendText(false, "next"); }
function playStep(e) { if (e) { playFrom(e, 0, true); paintAll(); } }
function pressPrev() {
  const {steps, k} = walkAt();
  if (turnOnWay() || k <= 1) return;
  playStep(steps[k - 2]);
}
function pressNext() {
  const {steps, k, n} = walkAt();
  if (turnOnWay()) return;
  if (k < n) { playStep(steps[k]); return; }   // an older step is on view: the one after it
  sendNext();
}
// Auto-play goes on from the step on view: the step after it when there is one, else "next" once the latest has been heard.
function walkGoOn() {
  const {steps, k, n} = walkAt();
  if (k < n) { playStep(steps[k]); return; }
  if (nextShows()) sendText(false, "next");
}
function pressAuto() {
  clearTimeout(autoTimer); autoTimer = 0;
  if (walkAuto) { walkAuto = false; paintNext(); return; }
  walkAuto = true;
  const {steps, k} = walkAt(), e = steps[k - 1];
  if (current && !audio.paused && !audio.ended) { paintNext(); return; }   // a step is being said: it goes on when it ends
  if (e && current && current.id === e.id && audio.paused && !audio.ended && audio.currentTime > 0) { togglePlay(); paintNext(); return; }   // paused: it plays on
  if (e && !walkHeard.has(e.id) && !turnOnWay() && playable(e) && !(current && current.id === e.id && audio.ended)) { playStep(e); return; }
  walkGoOn(); paintNext();
}
function walkOff() {
  clearTimeout(autoTimer); autoTimer = 0;
  if (!walkAuto) return;
  walkAuto = false; paintNext();
}
audio.addEventListener("ended", () => {
  if (!current || !walkSteps().some(e => e.id === current.id)) return;
  walkHeard.add(current.id);
  if (!walkAuto) return;
  clearTimeout(autoTimer);
  autoTimer = setTimeout(() => {
    autoTimer = 0;
    if (!walkAuto || !walkOn() || (current && !audio.paused && !audio.ended)) return;
    walkGoOn(); paintNext();
  }, AUTO_GAP_MS);
});

// ---- painting ---------------------------------------------------------------------------------------------------------------
const MAX_DOTS = 12;
function paintDots(box, k, n) {
  // the steps so far and one open dot for the step to come; a long walk shows the dots round the step on view
  const all = n + 1, from = Math.max(0, Math.min(k - Math.ceil(MAX_DOTS / 2), all - MAX_DOTS)), to = Math.min(all, from + MAX_DOTS);
  while (box.childElementCount < to - from) box.append(document.createElement("i"));
  while (box.childElementCount > to - from) box.lastElementChild.remove();
  [...box.children].forEach((d, j) => { const s = from + j + 1, c = s === k ? "cur" : s <= n ? "done" : ""; if (d.className !== c) d.className = c; });
  const label = t("walk.step", {n: k});
  if (box.getAttribute("aria-label") !== label) box.setAttribute("aria-label", label);
}
function paintWalkButtons(root, k, n) {
  const onWay = turnOnWay();
  for (const b of root.querySelectorAll("[data-walk]")) {
    const kind = b.dataset.walk;
    let tip, off = false;
    if (kind === "prev") { tip = t("walk.prev"); off = onWay || k <= 1; }
    else if (kind === "next") { tip = t("walk.next"); off = onWay || (k >= n && !nextSendable()); }
    else { tip = t(walkAuto ? "walk.autooff" : "walk.auto"); b.classList.toggle("playing", walkAuto); b.setAttribute("aria-pressed", String(walkAuto)); }
    if (b.disabled !== off) b.disabled = off;
    if (b.dataset.tip !== tip) { b.dataset.tip = tip; b.setAttribute("aria-label", tip); }
  }
}
function paintNext() {
  // a turn of the user's own that is not "next" (spoken, typed, or a press of an Ask card) stops the walk playing on
  const you = (view.entries || []).filter(e => e.who === "you" && !e.withdrawn).pop();
  if (youSeen === null) youSeen = you ? you.id : -1;
  else if (you && you.id !== youSeen) { youSeen = you.id; if (!isNext(you.text)) walkOff(); }
  if (recorder || (live && live.speech) || $("text").value.trim()) walkOff();
  const on = walkOn() && !(typeof buildFront === "function" && buildFront()), {k, n} = walkAt(), off = typeof panelHidden === "function" && panelHidden();
  const row = $("walkrow"), pill = $("pill");
  const rowShows = !!on && !off && pill.dataset.h === "rest" && !pill.hasAttribute("data-rec") && !$("text").value.trim();
  if (row.hidden !== !rowShows) row.hidden = !rowShows;
  const part = $("pillwalk");
  if (part.hidden !== (!on || !off)) part.hidden = !on || !off;
  if (!on) return;
  paintDots($("wdots"), k, n); paintWalkButtons(row, k, n);   // painted hidden too: it shows as it is when it comes back
  if (off) {
    const c = t("walk.count", {n: k});
    if ($("pillcount").textContent !== c) $("pillcount").textContent = c;
    paintWalkButtons(part, k, n);
  }
}
for (const b of document.querySelectorAll("[data-walk]")) {
  b.addEventListener("click", ev => { ev.stopPropagation(); ({prev: pressPrev, next: pressNext, auto: pressAuto})[b.dataset.walk](); });
}
$("text").addEventListener("input", () => { if ($("text").value.trim()) walkOff(); paintNext(); });   // a word typed is a turn of the user's own being made
for (const id of ["converse", "talk"]) if ($(id)) $(id).addEventListener("pointerdown", walkOff);   // the microphone pressed
document.addEventListener("talk:send", ev => { if (!isNext(ev.detail && ev.detail.text)) walkOff(); });

// ---- the tooltips of the round buttons: the word above the button, for a mouse ----
const wtip = (() => { const el = document.createElement("div"); el.className = "wtip"; el.setAttribute("aria-hidden", "true"); $("app").append(el); return el; })();
let wtipTimer = 0;
const hideWtip = () => { clearTimeout(wtipTimer); wtip.classList.remove("on"); };
document.addEventListener("pointerover", ev => {
  const b = ev.target && ev.target.closest && ev.target.closest(".wb,.pmic");
  if (!b || ev.pointerType !== "mouse") return;
  clearTimeout(wtipTimer);
  wtipTimer = setTimeout(() => {
    if (!b.isConnected || !b.dataset.tip || b.closest("[hidden]")) return;
    const r = b.getBoundingClientRect(), a = $("app").getBoundingClientRect();
    wtip.textContent = b.dataset.tip;
    const w = wtip.offsetWidth, x = Math.max(a.left + w / 2 + 6, Math.min(a.right - w / 2 - 6, r.left + r.width / 2));
    wtip.style.left = x - a.left + "px"; wtip.style.top = r.top - a.top - 8 + "px"; wtip.classList.add("on");
  }, 350);
});
document.addEventListener("pointerout", ev => { if (ev.target && ev.target.closest && ev.target.closest(".wb,.pmic")) hideWtip(); });
document.addEventListener("pointerdown", hideWtip);
