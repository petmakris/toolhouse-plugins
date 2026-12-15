// A screen board: a spotlight spec (the pages plugin's `spotlight` skill) on the stage. The screenshot fills the board
// and one balloon at a time explains the part being said, drawn by spotlight.js and spotlight.css of the webcompanion
// package, the two files the /spotlight page draws with. This file only says which part is on: every part has a keyed
// marker (part:p1, part:p2, ...) that applyFrame shows and lights, and paintScreen reads the frame's `cur` (else its
// focus) to pick the part, so the page draws what the frame names and guesses nothing. Nothing lit (frame 0, the rest
// frame, no scene): the screen shown last, with no ring and no balloon.
import "./spotlight.js";

const PART = /^part:(p\d+)$/;

// Inline HTML the spotlight's author wrote (a title with <code>, a link): made safe when DOMPurify is in, else
// shown as its words.
function safe(html) {
  const s = String(html ?? "");
  if (window.DOMPurify) {
    return window.DOMPurify.sanitize(s, { FORBID_TAGS: ["form", "meta", "iframe", "style", "base", "script", "link", "object", "embed", "img"] });
  }
  const d = document.createElement("div"); d.textContent = s.replace(/<[^>]*>/g, "");
  return d.innerHTML;
}
const plain = (html) => String(html ?? "").replace(/<[^>]*>/g, "").replace(/\s+/g, " ").trim();

function partsOf(src) {
  const out = [];
  src.screens.forEach((s, si) => s.steps.forEach((st) => out.push({ s, si, st, n: out.length + 1 })));
  return out;
}

// Builds the board. `imageUrl(path)` is where the stage serves a file of the spec's folder, `foot()` what stands over
// the stage's bottom centre ({w, h}, or null), `log(data)` takes what was drawn, for the postmortem.
export function renderScreen(box, src, { imageUrl, foot, log }) {
  box._sb?.ro?.disconnect();
  box.className = "visual screenb";
  const parts = partsOf(src);
  box.innerHTML = `<div class="sb-view"></div><div class="sb-keys">${parts.map((p) => `<i data-key="part:${p.st.id}"></i>`).join("")}</div>`;
  // the parts in words, for "Read the board as text" and a screen reader
  box.querySelectorAll(".sb-keys i").forEach((i, k) => { i.textContent = [plain(parts[k].st.title), plain([].concat(parts[k].st.text || []).join(" "))].filter(Boolean).join(": "); });
  const view = window.Spotlight.view(box.querySelector(".sb-view"), { safe });
  box._sb = { src, parts, imageUrl, foot, log, view, screen: 0, on: { key: "" }, ro: null };
  draw(box);
  if (typeof ResizeObserver === "function") { box._sb.ro = new ResizeObserver(() => draw(box)); box._sb.ro.observe(box); }
  return box;
}

// Draws the board again where it stands: its size, or what stands over its foot, changed.
export function refitScreen(box) { if (box._sb) draw(box); }

// Frame n of `scene`: the part a spot names (its label in place of the part's own words), else the part being said,
// else the one pointed at. A trace is the attention layer's light from part to part, so no balloon stands in its way;
// a find shows the screen its answer is on and lights nothing.
export function paintScreen(box, scene, n, beingSaid) {
  const sb = box._sb;
  if (!sb) return;
  const on = { part: null, also: [], label: null };
  if (scene && Array.isArray(scene.frames) && scene.frames.length) {
    const frame = scene.frames[Math.max(0, Math.min(n, scene.frames.length - 1))];
    const find = (keys) => (keys || []).map((k) => PART.exec(k)).filter(Boolean).map((m) => sb.parts.find((p) => p.st.id === m[1])).filter(Boolean);
    const att = (n > 0 && n < scene.rest && frame.att) || {}, spot = find(att.spot), trace = find(att.trace), asked = find(att.ask && [att.ask.key])[0];
    if (asked) sb.screen = asked.si;
    else if (trace.length > 1 && trace.every((p) => p.si === trace[0].si)) sb.screen = trace[0].si;
    else if (spot.length) { on.part = spot[0]; on.also = spot.slice(1).filter((p) => p.si === spot[0].si); on.label = att.label || null; }
    else on.part = find(beingSaid(scene, n)).pop() || find(frame.focus).pop() || null;
  }
  if (on.part) sb.screen = on.part.si;
  sb.on = on;
  box.dataset.part = on.part ? on.part.st.id : "";
  draw(box);
}

function draw(box) {
  const sb = box._sb;
  if (!sb || !box.isConnected) return;
  const s = sb.src.screens[sb.screen], { part, also, label } = sb.on, picture = !!(s.image || s.html);
  const notes = part ? [{ key: part.st.id, boxes: part.st.boxes, focus: part.st.focus, n: part.st.n ?? part.n, title: label?.t || part.st.title,
    text: label?.s || part.st.text, more: window.Spotlight.facts(part.st, safe) }] : [];
  const at = sb.view.show({
    screen: picture ? s : null, url: s.image ? sb.imageUrl(s.image) : "", alt: [s.alt || s.label, s.source, sb.src.footer].filter(Boolean).map(plain).join(" · "),
    notes, rings: [...(also || []).map((p) => p.st), ...(part?.st.rings ? [{ boxes: part.st.rings }] : [])],
    pad: 14, most: 2, foot: sb.foot?.() || null, boxes: s.steps.flatMap((st) => st.boxes || []),
  });
  if (!at) return;
  at.ready.then((d) => {
    for (const a of d.layer.parentNode?.querySelectorAll(".sl-bal a[href]") || []) { a.target = "_blank"; a.rel = "noopener"; }
    const say = JSON.stringify([part?.st.id, s.id, d.sides, d.narrow, box.clientWidth, box.clientHeight]);
    if (say === sb.said || !d.layer.isConnected) return;
    sb.said = say;
    sb.log?.({ part: part?.st.id || null, screen: s.id, balloon: d.sides[0] || null, narrow: d.narrow, pixels_read: d.read, w: box.clientWidth, h: box.clientHeight });
  });
}

// Where a part is on the page, in client coordinates: {x, y, w, h}, or null when its screen is not the one shown.
export function screenPartRect(box, id) {
  const sb = box._sb, p = sb && sb.parts.find((q) => q.st.id === id);
  if (!p || p.si !== sb.screen) return null;
  const rs = sb.view.rects(p.st);
  if (!rs.length) return null;
  const host = box.querySelector(".sb-view"), h = host.getBoundingClientRect(), z = h.width / (host.offsetWidth || 1) || 1;
  const x = Math.min(...rs.map((r) => r.x)), y = Math.min(...rs.map((r) => r.y));
  const r = Math.max(...rs.map((q) => q.x + q.w)), b = Math.max(...rs.map((q) => q.y + q.h));
  return { x: h.left + (x - host.scrollLeft) * z, y: h.top + (y - host.scrollTop) * z, w: (r - x) * z, h: (b - y) * z };
}

// The part under a tap: the balloon's own, else the smallest part whose box holds the point (a part may stand inside
// another: one tab, and the row of tabs). Null when there is none.
export function screenPartAt(box, e) {
  const sb = box._sb, bal = e.target?.closest?.(".sl-bal[data-part]");
  if (!sb) return null;
  if (bal) return bal.dataset.part;
  let best = null;
  for (const p of sb.parts) {
    const r = screenPartRect(box, p.st.id);
    if (r && e.clientX >= r.x && e.clientX <= r.x + r.w && e.clientY >= r.y && e.clientY <= r.y + r.h && (!best || r.w * r.h < best.area)) best = { id: p.st.id, area: r.w * r.h };
  }
  return best && best.id;
}
