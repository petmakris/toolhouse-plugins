// The attention layer: what the voice does to bring a part of a board into view, on every board whose parts the stage
// can find (a depth board's nodes, a screen's parts, a map's boxes, a flowchart's nodes, a sequence's steps, a table's
// rows, code lines). One layer per view, over the board's box, redrawn on every animation frame while the board is in
// front, so it rides a camera flight, a resize and a theme change.
//
// A frame of the board's scene may carry `att` (talk.py compiles it from the tags):
//   {spot: [keys], label?: {t, s}}   each part ringed with a pulse, the rest dimmed; with a label, a balloon beside the
//                                    first part joined to it by a dashed curve, placed where it hides the fewest parts. On a
//                                    screen board the ring and the balloon are the board's own (screenboard.js): no dimming
//   {trace: [keys]}                  a light runs part to part, edge to edge; each part rings as the light reaches it
//   {ask: {key, name, q, hint}}      a banner asks the person to find a part; the next tap on a part answers it: the
//                                    right one turns green and posts stage:found, a wrong one says so, the hint shows
//                                    after two wrong taps; Give up posts stage:gaveup
// On a world board (webcompanion's world page) every box comes from the page's `canvasWorld.rect(key)`, the parts are
// the entities and parts its world:ready named, and a find is answered by its world:tap. Keys there are `node:<world key>` or bare, and are read bare.
// Keys are the board's own (`node:ID` on a depth board, `part:p3` on a screen, `box:x` on a map, `row#2`, `line:14`).
//
// Around the board the layer keeps the person's score: a tick on every part seen (lit by the voice in any frame up to
// the one shown, opened by the person, or found by them), and in the board's header "N of M parts seen here",
// "Deepest level L of D" (depth boards) and "N of K found" (asks); a world and a screen board carry none of these. No row of stops or "You are at" at the board's foot
// (14 December 2026: no breadcrumbs): one moves between levels by zooming.
//
// What the voice lit is worked out from the frames alone, so a seek, a step back or a replay draws the same picture as
// playing straight through (the stage's rule 5). What the person did (found, gave up, opened) is kept per view.
import { w as wd } from "./words.js";
import { worldKey } from "./world.js";
import { screenPartAt, screenPartRect } from "./screenboard.js";

const NS = "http://www.w3.org/2000/svg";
const PAD = 10;                         // the ring stands this far off its part
const TRACE_MS = (n) => 2600 + 500 * n;
const GROW_MS = 2600;
const reduced = () => typeof matchMedia === "function" && matchMedia("(prefers-reduced-motion: reduce)").matches;
const now = () => (typeof performance !== "undefined" ? performance.now() : Date.now());
const NOT_PARTS = /^(edge:|mode:|cell#|old:|route:)/;   // keys that are not a part a person looks at
let uid = 0;

export function hasAttention(scene) {
  return !!scene && Array.isArray(scene.frames) && scene.frames.some((f) => f && f.att);
}

function stateOf(v) {
  return v.att || (v.att = {
    userSeen: new Set(), found: new Map(), tries: new Map(), gaveUp: new Set(), shownHint: new Set(),
    layer: null, hud: null, raf: 0, trace: null, grow: null, flash: null, cur: null, n: null, scene: null, box: null,
    env: null, wired: new WeakSet(), down: null, seenVoice: new Set(), balloonSide: "",
  });
}

const clampN = (scene, n) => Math.max(0, Math.min(n, scene.frames.length - 1));
const isDepth = (box) => !!box && box.classList.contains("depthb");
const isScreen = (box) => !!box && box.classList.contains("screenb");
const isWorld = (box) => !!box && box.classList.contains("worldb");
const attSame = (a, b) => JSON.stringify(a || null) === JSON.stringify(b || null);

// ---- What the voice has lit, from the frames alone --------------------------------------------------------------
function voiceSeen(scene, n) {
  const out = new Set();
  const last = Math.min(n, scene.rest - 1);
  for (let i = 1; i <= last; i++) {
    const f = scene.frames[i] || {}, a = f.att || {};
    const hidden = a.ask ? a.ask.key : null;   // the answer to a question is never ticked for the person
    for (const k of f.focus || []) if (k !== hidden) out.add(k);
    for (const k of a.spot || []) out.add(k);
    for (const k of a.trace || []) out.add(k);
  }
  return out;
}
// The answer to a find is never lit by the board itself: it leaves the frame's focus (and what is said) before the
// board sees it, so only the attention layer knows it.
export function hideAnswers(scene) {
  if (!scene || !Array.isArray(scene.frames)) return scene;
  for (const f of scene.frames) {
    const k = f && f.att && f.att.ask && f.att.ask.key;
    if (!k) continue;
    if (Array.isArray(f.focus)) f.focus = f.focus.filter((x) => x !== k);
    if (Array.isArray(f.cur)) f.cur = f.cur.filter((x) => x !== k);
  }
  return scene;
}

// Whether every part a frame names is drawn and inside the depth frame: then a spot or trace needs no camera move.
export function depthInView(v, ids) {
  const fr = v.depth && v.depth.frame && v.depth.frame.getBoundingClientRect();
  if (!fr || !ids.length) return false;
  return ids.every((id) => {
    const r = depthRect(v, id);
    return r && r.w >= 24 && r.x >= fr.left && r.y >= fr.top && r.x + r.w <= fr.left + fr.width && r.y + r.h <= fr.top + fr.height;
  });
}

// ---- Finding a key's box on the page, in client coordinates ------------------------------------------------------
function depthDoc(v) {
  try { return v.depth && v.depth.frame && v.depth.frame.contentDocument; } catch { return null; }
}
function depthApi(v) {
  try { return v.depth && v.depth.frame && v.depth.frame.contentWindow && v.depth.frame.contentWindow.canvasDepth; } catch { return null; }
}
function rectOfEl(el) {
  if (!el || !el.getBoundingClientRect) return null;
  const r = el.getBoundingClientRect();
  return r && r.width > 1 && r.height > 1 ? { x: r.left, y: r.top, w: r.width, h: r.height } : null;
}
function union(rs) {
  rs = rs.filter(Boolean);
  if (!rs.length) return null;
  const x = Math.min(...rs.map((r) => r.x)), y = Math.min(...rs.map((r) => r.y));
  const r = Math.max(...rs.map((r) => r.x + r.w)), b = Math.max(...rs.map((r) => r.y + r.h));
  return { x, y, w: r - x, h: b - y };
}
function depthRect(v, id) {
  const doc = depthDoc(v);
  if (!doc) return null;
  const el = doc.querySelector(`.dn[data-id="${CSS.escape(id)}"]`);
  if (!el) {   // a region of a screen inside the picture: LEAF/PART
    const reg = id.includes("/") && doc.querySelector(`.dn-region-part[data-id="${CSS.escape(id)}"]`);
    return reg ? rectOfEl(reg) : null;
  }
  const card = el.querySelector(":scope > .v2-card");
  let r = null;
  if (card) {
    const op = +(doc.defaultView ? doc.defaultView.getComputedStyle(card).opacity : 1);
    if (op > 0.3) r = rectOfEl(card);
  }
  r = r || rectOfEl(el);
  if (!r) return null;
  const f = v.depth.frame.getBoundingClientRect();
  return { x: r.x + f.left, y: r.y + f.top, w: r.w, h: r.h };
}
function worldApi(v) {
  try { return v.world && v.world.frame && v.world.frame.contentWindow && v.world.frame.contentWindow.canvasWorld; } catch { return null; }
}
function worldRect(v, key) {
  const api = worldApi(v);
  if (!api || typeof api.rect !== "function") return null;
  let r = null;
  try { r = api.rect(worldKey(key)); } catch { return null; }
  if (!r || !(r.w > 1) || !(r.h > 1)) return null;
  const f = v.world.frame.getBoundingClientRect();
  return { x: r.x + f.left, y: r.y + f.top, w: r.w, h: r.h };
}
// Whether every key is drawn and inside the world's frame: then a spot or trace needs no camera move.
export function worldInView(v, keys) {
  const fr = v.world && v.world.frame && v.world.frame.getBoundingClientRect();
  if (!fr || !keys || !keys.length) return false;
  return keys.every((k) => {
    const r = worldRect(v, k);
    return r && r.w >= 24 && r.x >= fr.left && r.y >= fr.top && r.x + r.w <= fr.left + fr.width && r.y + r.h <= fr.top + fr.height;
  });
}
const worldParts = (v) => (v.world ? [...(v.world.entities || []).map((e) => e.id), ...(v.world.parts || []).map((p) => p.key)].filter(Boolean) : []);
function worldName(v, key) {
  const k = worldKey(key), d = v.world || {};
  const e = (d.entities || []).find((x) => x.id === k) || (d.parts || []).find((x) => x.key === k);
  return e ? String(e.name || k) : null;
}
function rectOf(v, box, key) {
  if (!key) return null;
  if (isDepth(box)) return key.startsWith("node:") ? depthRect(v, key.slice(5)) : null;
  if (isWorld(box)) return worldRect(v, key);
  if (isScreen(box)) return key.startsWith("part:") ? screenPartRect(box, key.slice(5)) : null;
  const els = box.querySelectorAll(`[data-key="${CSS.escape(key)}"]`);
  return union([...els].map(rectOfEl));
}
function partKeys(v, box) {
  if (isDepth(box)) {
    const doc = depthDoc(v);
    return doc ? [...doc.querySelectorAll(".dn[data-id]")].map((e) => "node:" + e.dataset.id) : [];
  }
  if (isWorld(box)) return worldParts(v);
  if (isScreen(box) && box._sb) return box._sb.parts.filter((p) => p.si === box._sb.screen).map((p) => "part:" + p.st.id);
  return [...new Set([...box.querySelectorAll("[data-key]")].map((e) => e.dataset.key))].filter((k) => !NOT_PARTS.test(k));
}
function nameOf(v, box, key, el) {
  if (isWorld(box)) return worldName(v, key) || worldKey(key);
  if (key.startsWith("node:")) {
    const api = depthApi(v), n = api && api.nodes().find((x) => x.id === key.slice(5));
    if (n) return n.title;
  }
  if (isScreen(box) && key.startsWith("part:") && box._sb) {
    const p = box._sb.parts.find((q) => q.st.id === key.slice(5));
    if (p) return String(p.st.title || key).replace(/<[^>]*>/g, "");
  }
  const t = el && el.textContent ? el.textContent.replace(/\s+/g, " ").trim() : "";
  return t ? t.slice(0, 48) : key.replace(/^[a-z]+[:#]/, "");
}

// ---- The layer ---------------------------------------------------------------------------------------------------
function svgEl(name, attrs, parent) {
  const e = document.createElementNS(NS, name);
  for (const [k, val] of Object.entries(attrs || {})) e.setAttribute(k, val);
  if (parent) parent.append(e);
  return e;
}
function ensureLayer(v, s) {
  if (s.layer && s.layer.isConnected) return s.layer;
  const id = "attm" + ++uid;
  const L = document.createElement("div");
  L.className = "att-layer";
  L.setAttribute("aria-hidden", "true");
  L.innerHTML = `<svg class="att-fx"><defs><mask id="${id}"><rect class="att-mfull" x="0" y="0" width="100%" height="100%" fill="#fff"/><g class="att-holes"></g></mask></defs>` +
    `<rect class="att-dim" x="0" y="0" width="100%" height="100%" mask="url(#${id})" opacity="0"/><g class="att-rings"></g><g class="att-traces"><path class="att-trail"/><circle class="att-comet" r="0"/></g><g class="att-conns"></g></svg>` +
    `<div class="att-pulses"></div><div class="att-ticks"></div><div class="att-balloon"><div class="att-bt"></div><div class="att-bs"></div></div>` +
    `<div class="att-quest" hidden><div class="att-qic"><svg viewBox="0 0 24 24"><path d="M12 2l3 6.5 7 .9-5.1 4.8 1.3 7L12 17.8 5.8 21.2l1.3-7L2 9.4l7-.9z"/></svg></div>` +
    `<div class="att-qtx"><div class="att-qk"></div><div class="att-qt"></div><div class="att-qn"></div></div>` +
    `<button type="button" class="att-hint"></button><button type="button" class="att-giveup"></button></div>`;
  L.querySelector(".att-hint").addEventListener("click", () => { const a = s.cur && s.cur.ask; if (a) { s.shownHint.add(a.key); draw(v, s); } });
  L.querySelector(".att-giveup").addEventListener("click", () => {
    const a = s.cur && s.cur.ask;
    if (!a || s.found.has(a.key) || s.gaveUp.has(a.key)) return;
    s.gaveUp.add(a.key);
    s.env.post({ type: "stage:gaveup", view: v.body.name, q: a.q || "" });
    draw(v, s);
  });
  v.pane.append(L);
  s.layer = L;
  s.ringSig = null;   // a new layer has no rings yet
  return L;
}
function ensureHud(v, s) {
  const row = v.pane.querySelector(".phead .prow");
  if (!row) return null;
  if (s.hud && s.hud.isConnected && s.hud.parentNode === row) return s.hud;
  const h = document.createElement("span");
  h.className = "att-hud";
  h.innerHTML = `<span class="att-chip att-seen"><b></b><i class="att-meter"><i></i></i></span><span class="att-chip att-deep" hidden></span><span class="att-chip att-found" hidden></span>`;
  row.insertBefore(h, row.querySelector(".pbtns"));
  s.hud = h;
  return h;
}
function teardown(v) {
  const s = v.att;
  if (!s) return;
  if (s.raf) cancelAnimationFrame(s.raf);
  s.raf = 0;
  if (s.layer) s.layer.remove();
  if (s.hud) s.hud.remove();
  s.layer = s.hud = null;
}

// ---- Painting a frame ---------------------------------------------------------------------------------------------
// Called by the stage each time a board shows a frame (paintFrame). `env`: {post(msg), takeCamera(ids)}.
export function paintAttention(v, box, scene, n, forward, env) {
  const depth = isDepth(box), world = isWorld(box);
  if (!box || !scene || !scene.frames || !(hasAttention(scene) || world || (depth && scene.frames.some((f) => (f.focus || []).some((k) => k.startsWith("node:")))))) {
    teardown(v);
    return;
  }
  const s = stateOf(v);
  s.box = box; s.scene = scene; s.env = env;
  const f = scene.frames[clampN(scene, n)];
  const att = n > 0 && n < scene.rest ? f.att || null : null;
  const changed = !attSame(att, s.cur) || s.n !== n;
  if (att && att.trace && att.trace.length > 1) {
    if (changed) s.trace = { keys: att.trace, t0: forward && !reduced() ? now() : -Infinity, ms: TRACE_MS(att.trace.length) };
  } else s.trace = null;
  if (changed) s.flash = null;
  s.cur = att; s.n = n;
  // the part the voice is on is drawn as being said (rule 1 of the stage), also when the voice only took the camera
  // there (a go, no spot or trace): on a world and a depth board, where nothing else marks it, it is ringed and
  // nothing is dimmed. Boards that draw their own being-said part (code, tables, diagrams) need no ring.
  s.said = (world || depth) && n > 0 && n < scene.rest && !(att && (att.spot || att.trace)) ? (f.cur || []) : [];
  s.norm = world ? worldKey : (k) => k;
  s.seenVoice = new Set([...voiceSeen(scene, n)].map(s.norm));
  ensureLayer(v, s);
  ensureHud(v, s);
  wireTaps(v, s, box);
  schedule(v, s);
}

// A depth board shown again with more parts: the new ones are lit for a beat as they grow in.
export function growDepth(v, ids) {
  const s = v.att;
  if (!s || !ids || !ids.length) return;
  s.grow = { keys: ids.map((i) => "node:" + i), until: now() + GROW_MS };
  schedule(v, s);
}

// Whether a find is out and not answered yet: the board then waits for the tap (stage.js, restAfter).
export function askOpen(v) {
  const s = v.att, a = s && s.cur && s.cur.ask;
  return !!a && !s.found.has(a.key) && !s.gaveUp.has(a.key);
}

// The parts the person has seen, for the stage's own checks and the tests.
export function seenKeys(v) {
  const s = v.att;
  if (!s) return [];
  const norm = s.norm || ((k) => k);
  return [...new Set([...s.seenVoice, ...s.userSeen, ...s.found.keys(), ...s.gaveUp].map(norm))];
}

function schedule(v, s) {
  if (s.raf) return;
  s.raf = requestAnimationFrame(() => tick(v, s));
}
function tick(v, s) {
  s.raf = 0;
  if (!s.layer || !s.layer.isConnected) return;
  if (v.pane.hidden) return;   // the stage paints again when the board comes back to the front
  draw(v, s);
  schedule(v, s);
}

// ---- Drawing ------------------------------------------------------------------------------------------------------
function rel(r, L) { return r && { x: r.x - L.left, y: r.y - L.top, w: r.w, h: r.h, cx: r.x - L.left + r.w / 2, cy: r.y - L.top + r.h / 2 }; }

function draw(v, s) {
  const box = s.box, L = s.layer;
  if (!box || !L) return;
  const pr = v.pane.getBoundingClientRect(), br = box.getBoundingClientRect();
  L.classList.toggle("att-screen", isScreen(box));
  L.style.left = br.left - pr.left + "px"; L.style.top = br.top - pr.top + "px";
  L.style.width = br.width + "px"; L.style.height = br.height + "px";
  const LR = { left: br.left, top: br.top }, W = br.width, H = br.height;
  const at = (key) => rel(rectOf(v, box, key), LR);
  const att = s.cur || {};
  const t = now();

  // the person's own reading of a depth board counts as seen
  const api = isDepth(box) ? depthApi(v) : null;
  if (api) { try { const rd = api.reading(); if (rd) s.userSeen.add("node:" + rd); } catch {} }
  if (isWorld(box) && v.world && v.world.where) s.userSeen.add(worldKey(v.world.where));

  // what is ringed, and whether the rest is dimmed
  const rings = [];   // {key, tone}
  let dim = false;
  // on a world the ring alone points: dimming a screen's picture hid the words around the part (14 December 2026)
  // on a screen board the part itself carries the dashed ring and the balloon (screenboard.js), so a spot adds nothing here
  if (att.spot && !isScreen(box)) { for (const k of att.spot) rings.push({ key: k, tone: "" }); dim = !isWorld(box); }
  if (s.trace) {
    const tr = s.trace, f = Math.max(0, Math.min(1, (t - tr.t0) / tr.ms));
    const reach = f >= 1 ? tr.keys.length - 1 : Math.floor(f * (tr.keys.length - 1) + 0.02);
    for (let i = 0; i <= reach; i++) rings.push({ key: tr.keys[i], tone: "" });
    dim = !isScreen(box);
  }
  for (const k of s.said || []) rings.push({ key: k, tone: "" });   // a ring, nothing dimmed
  if (att.ask) {
    const k = att.ask.key;
    if (s.found.has(k) || s.gaveUp.has(k)) rings.push({ key: k, tone: "good" });
  }
  if (s.flash && s.flash.until > t) rings.push({ key: s.flash.key, tone: "bad" });
  if (s.grow && s.grow.until > t) for (const k of s.grow.keys) rings.push({ key: k, tone: "grow" });
  else s.grow = null;

  const svg = L.querySelector(".att-fx"), holes = svg.querySelector(".att-holes"), ringG = svg.querySelector(".att-rings"), conns = svg.querySelector(".att-conns");
  // the rings and the dim's holes are built again only when one moves: rebuilt on every animation frame, the full-board
  // mask was painted again each frame (24 fps on a world in software rendering, 59 without) and the pulse restarted
  const drawn = [];
  const boxes = new Map();
  for (const r of rings) {
    const b = boxes.get(r.key) || at(r.key);
    if (!b) continue;
    boxes.set(r.key, b);
    const rad = Math.min(20, b.h / 3 + PAD);
    drawn.push({ key: r.key, tone: r.tone, geo: { x: Math.round(b.x - PAD), y: Math.round(b.y - PAD), width: Math.round(b.w + 2 * PAD), height: Math.round(b.h + 2 * PAD), rx: Math.round(rad) } });
  }
  const anyHole = dim && drawn.some((r) => r.tone !== "grow");
  const sig = JSON.stringify([dim, reduced(), drawn]);
  if (sig !== s.ringSig) {
    s.ringSig = sig;
    const pulses = L.querySelector(".att-pulses");
    holes.replaceChildren(); ringG.replaceChildren(); pulses.replaceChildren();
    for (const { key, tone, geo } of drawn) {
      if (dim && tone !== "grow") svgEl("rect", { ...geo, fill: "#000" }, holes);
      svgEl("rect", { ...geo, class: "att-ring" + (tone ? " att-" + tone : ""), "data-key": key }, ringG);
      // the pulse is HTML that animates only transform and opacity, so the compositor runs it with no repaint of the board
      if (!reduced()) {
        const p = document.createElement("i");
        p.className = "att-pulse" + (tone ? " att-" + tone : "");
        p.style.left = geo.x + "px"; p.style.top = geo.y + "px"; p.style.width = geo.width + "px"; p.style.height = geo.height + "px";
        p.style.borderRadius = geo.rx + "px";
        p.style.setProperty("--sx", String(1 + 20 / Math.max(1, geo.width))); p.style.setProperty("--sy", String(1 + 20 / Math.max(1, geo.height)));
        pulses.append(p);
      }
    }
  }
  svg.querySelector(".att-dim").setAttribute("opacity", dim && anyHole ? "1" : "0");

  drawTrace(s, svg, at, t);
  drawBalloon(v, s, L, att, at, W, H, conns);
  drawTicks(v, s, L, at, W, isWorld(box) || isScreen(box));
  drawQuest(s, L, att);
  drawHud(v, s, box, api);
}

// a cubic from part to part, leaving one edge and entering the facing one
function legs(pts) {
  const out = [];
  for (let i = 1; i < pts.length; i++) {
    const a = pts[i - 1], b = pts[i];
    let p0, p3, c1, c2;
    if (b.x >= a.x + a.w - 4) { p0 = [a.x + a.w + PAD, a.cy]; p3 = [b.x - PAD, b.cy]; const m = (p0[0] + p3[0]) / 2; c1 = [m, p0[1]]; c2 = [m, p3[1]]; }
    else if (b.x + b.w <= a.x + 4) { p0 = [a.x - PAD, a.cy]; p3 = [b.x + b.w + PAD, b.cy]; const m = (p0[0] + p3[0]) / 2; c1 = [m, p0[1]]; c2 = [m, p3[1]]; }
    else if (b.cy > a.cy) { p0 = [a.cx, a.y + a.h + PAD]; p3 = [b.cx, b.y - PAD]; const m = (p0[1] + p3[1]) / 2; c1 = [p0[0], m]; c2 = [p3[0], m]; }
    else { p0 = [a.cx, a.y - PAD]; p3 = [b.cx, b.y + b.h + PAD]; const m = (p0[1] + p3[1]) / 2; c1 = [p0[0], m]; c2 = [p3[0], m]; }
    out.push([p0, c1, c2, p3]);
  }
  return out;
}
const bez = ([p0, p1, p2, p3], u) => { const m = 1 - u; return [0, 1].map((i) => m * m * m * p0[i] + 3 * m * m * u * p1[i] + 3 * m * u * u * p2[i] + u * u * u * p3[i]); };
function legLen(leg) { let L = 0, p = leg[0]; for (let i = 1; i <= 16; i++) { const q = bez(leg, i / 16); L += Math.hypot(q[0] - p[0], q[1] - p[1]); p = q; } return L; }

function drawTrace(s, svg, at, t) {
  const trail = svg.querySelector(".att-trail"), comet = svg.querySelector(".att-comet");
  const tr = s.trace;
  const pts = tr ? tr.keys.map(at) : [];
  if (!tr || pts.some((p) => !p)) { trail.setAttribute("d", ""); comet.setAttribute("r", "0"); return; }
  const ls = legs(pts), lens = ls.map(legLen), total = lens.reduce((a, b) => a + b, 0) || 1;
  trail.setAttribute("d", ls.map(([p0, c1, c2, p3]) => `M${p0[0]},${p0[1]} C${c1[0]},${c1[1]} ${c2[0]},${c2[1]} ${p3[0]},${p3[1]}`).join(" "));
  const f = Math.max(0, Math.min(1, (t - tr.t0) / tr.ms));
  trail.style.strokeDasharray = `${total} ${total}`;
  trail.style.strokeDashoffset = String(total * (1 - f));
  if (f >= 1) { comet.setAttribute("r", "0"); return; }
  let d = f * total, i = 0;
  while (i < ls.length - 1 && d > lens[i]) { d -= lens[i]; i++; }
  const p = bez(ls[i], lens[i] ? Math.min(1, d / lens[i]) : 1);
  comet.setAttribute("cx", p[0]); comet.setAttribute("cy", p[1]); comet.setAttribute("r", "8");
}

function drawBalloon(v, s, L, att, at, W, H, conns) {
  const bl = L.querySelector(".att-balloon");
  const label = att.label && att.spot && att.spot.length && !isScreen(s.box) ? att.label : null;
  bl.querySelector(".att-bt").textContent = label ? label.t || "" : "";
  const bs = bl.querySelector(".att-bs"); bs.textContent = label ? label.s || "" : ""; bs.hidden = !(label && label.s);
  const b = label ? at(att.spot[0]) : null;   // drawn only beside a part it can find
  if (!b) { bl.classList.remove("on"); conns.replaceChildren(); return; }
  bl.classList.add("on");
  const bw = Math.min(300, Math.max(160, W - 32)), bh = bl.offsetHeight || 90, gap = 56;
  bl.style.width = bw + "px";
  const spotted = new Set(att.spot);
  const others = partKeys(v, s.box).filter((k) => !spotted.has(k)).map(at).filter((o) => o && o.w < W * 0.5);
  const cy = (y) => Math.max(16, Math.min(H - bh - 16, y)), cx = (x) => Math.max(16, Math.min(W - bw - 16, x));
  const cands = [
    { side: "r", left: b.x + b.w + gap, top: cy(b.cy - bh / 2) },
    { side: "l", left: b.x - gap - bw, top: cy(b.cy - bh / 2) },
    { side: "b", left: cx(b.cx - bw / 2), top: b.y + b.h + gap },
    { side: "t", left: cx(b.cx - bw / 2), top: b.y - gap - bh },
  ].filter((c) => c.left >= 8 && c.left + bw <= W - 8 && c.top >= 8 && c.top + bh <= H - 8);
  const hides = (c) => others.reduce((a, o) => a + Math.max(0, Math.min(c.left + bw, o.x + o.w) - Math.max(c.left, o.x)) * Math.max(0, Math.min(c.top + bh, o.y + o.h) - Math.max(c.top, o.y)), 0);
  for (const c of cands) c.cost = hides(c) + (c.side === s.balloonSide ? 0 : 1500);
  cands.sort((a, c) => a.cost - c.cost);
  const p = cands[0] || { side: "b", left: cx(b.cx - bw / 2), top: cy(b.y + b.h + gap) };
  s.balloonSide = p.side;
  bl.style.left = p.left + "px"; bl.style.top = p.top + "px";
  const x1 = p.side === "r" ? b.x + b.w + PAD : p.side === "l" ? b.x - PAD : b.cx;
  const y1 = p.side === "b" ? b.y + b.h + PAD : p.side === "t" ? b.y - PAD : b.cy;
  const x2 = p.side === "r" ? p.left : p.side === "l" ? p.left + bw : p.left + bw / 2;
  const y2 = p.side === "b" ? p.top : p.side === "t" ? p.top + bh : p.top + 26;
  const d = p.side === "b" || p.side === "t" ? `M${x1},${y1} C${x1},${(y1 + y2) / 2} ${x2},${(y1 + y2) / 2} ${x2},${y2}`
    : `M${x1},${y1} C${(x1 + x2) / 2},${y1} ${(x1 + x2) / 2},${y2} ${x2},${y2}`;
  let conn = conns.querySelector(".att-conn");
  if (!conn) conn = svgEl("path", { class: "att-conn" }, conns);
  if (conn.getAttribute("d") !== d) conn.setAttribute("d", d);
}

const CHECK = '<svg viewBox="0 0 24 24"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg>';
function drawTicks(v, s, L, at, W, bare) {
  const holder = L.querySelector(".att-ticks");
  // a world and a screen board carry no "seen" ticks: a check over a screenshot's button covered its label
  const keys = bare ? [] : seenKeys(v).filter((k) => !NOT_PARTS.test(k));
  const have = new Map([...holder.children].map((e) => [e.dataset.key, e]));
  for (const k of keys) {
    let e = have.get(k);
    if (!e) { e = document.createElement("i"); e.className = "att-tick att-new"; e.dataset.key = k; e.innerHTML = CHECK; holder.append(e); }
    have.delete(k);
    const b = at(k);
    const show = !!b && b.w >= 30 && b.w <= W * 0.4;
    e.classList.toggle("on", show);
    if (show) { e.style.left = b.x + b.w - 4 + "px"; e.style.top = b.y + 4 + "px"; }
  }
  for (const e of have.values()) e.remove();   // a step back: what the voice had not lit yet loses its tick
}

function drawQuest(s, L, att) {
  const q = L.querySelector(".att-quest"), a = att.ask;
  const open = !!a && !s.found.has(a.key) && !s.gaveUp.has(a.key);
  q.hidden = !open;
  if (!open) return;
  q.querySelector(".att-qk").textContent = wd("att.yourturn");
  q.querySelector(".att-qt").textContent = a.q || "";
  const hint = (s.tries.get(a.key) || 0) >= 2 || s.shownHint.has(a.key);
  q.querySelector(".att-qn").textContent = hint && a.hint ? a.hint : wd("att.tap");
  const hb = q.querySelector(".att-hint");
  hb.textContent = wd("att.hint"); hb.hidden = !a.hint || hint;
  q.querySelector(".att-giveup").textContent = wd("att.giveup");
}

function setText(el, text) { if (el.textContent !== text) el.textContent = text; }
function drawHud(v, s, box, api) {
  const h = ensureHud(v, s);
  if (!h) return;
  // A world and a screen board are pictures to look at: they carry no counters, no level and no "found" chip (a world
  // since 14 December 2026, a screen since 15 December 2026).
  h.hidden = isWorld(box) || isScreen(box);
  if (h.hidden) return;
  const seen = new Set(seenKeys(v));
  // the parts in view: on a depth board the children of the frame the camera reads, elsewhere the board's parts
  let here = [];
  if (api) {
    try {
      const nodes = api.nodes(), rd = api.reading();
      let n = nodes.find((x) => x.id === rd) || nodes.find((x) => !x.parent);
      if (n && n.leaf && n.parent) n = nodes.find((x) => x.id === n.parent);
      here = n ? nodes.filter((x) => x.parent === n.id).map((x) => "node:" + x.id) : [];
      const deep = h.querySelector(".att-deep");
      const D = Math.max(1, ...nodes.map((x) => x.depth + 1));
      const depthOf = new Map(nodes.map((x) => [x.id, x.depth + 1]));
      let L = 1;
      for (const k of seen) if (k.startsWith("node:")) L = Math.max(L, depthOf.get(k.slice(5)) || 1);
      deep.hidden = false;
      setText(deep, wd("att.deep", { l: L, d: D }));
    } catch { here = []; }
  } else if (isWorld(box)) {
    here = worldHere(v);
    const deep = h.querySelector(".att-deep"), { level, levels } = worldDepth(v, seen);
    deep.hidden = levels < 2;
    if (levels >= 2) setText(deep, wd("att.deep", { l: level, d: levels }));
  } else {
    here = partKeys(v, box);
    h.querySelector(".att-deep").hidden = true;
  }
  const got = here.filter((k) => seen.has(k)).length;
  setText(h.querySelector(".att-seen b"), wd("att.seen", { n: got, m: here.length }));
  h.querySelector(".att-meter > i").style.width = (here.length ? (100 * got) / here.length : 0) + "%";
  h.querySelector(".att-seen").hidden = !here.length;
  const asks = [...new Set(s.scene.frames.filter((f) => f.att && f.att.ask).map((f) => f.att.ask.key))];
  const fc = h.querySelector(".att-found");
  fc.hidden = !asks.length;
  if (asks.length) setText(fc, wd("att.found", { n: asks.filter((k) => s.found.has(k)).length, k: asks.length }));
}

// A world's parts in view: the entities inside the one the person is at and the parts of its media, else the top level.
function worldHere(v) {
  const d = v.world || {}, ents = d.entities || [], parts = d.parts || [];
  const at = d.where ? worldKey(d.where).split("#")[0] : null;
  const kids = at ? ents.filter((e) => e.parent === at).map((e) => e.id) : [];
  const own = at ? parts.filter((p) => String(p.key).startsWith(at + "#") || String(p.key).startsWith(at + "/")).map((p) => p.key) : [];
  const here = [...kids, ...own];
  return here.length ? here : ents.filter((e) => !e.parent).map((e) => e.id);
}
// How deep the person has been: an entity's level is one more than its parent's; a part (id#part, id/node) one more
// than its entity, a node of a Zoomable one more for each step of its path.
function worldDepth(v, seen) {
  const d = v.world || {}, ents = d.entities || [];
  const byId = new Map(ents.map((e) => [e.id, e]));
  const lv = (id, guard = 0) => { const e = byId.get(id); return !e || !e.parent || guard > 32 ? 1 : 1 + lv(e.parent, guard + 1); };
  const keyLevel = (k) => {
    const [head, part] = String(k).split("#");
    const [id, ...path] = head.split("/");
    return byId.has(id) ? lv(id) + path.length + (part ? 1 : 0) : 0;
  };
  const all = [...ents.map((e) => e.id), ...(d.parts || []).map((p) => p.key)];
  const levels = Math.max(1, ...all.map(keyLevel));
  const level = Math.max(1, ...[...seen].map(keyLevel));
  return { level, levels };
}

// ---- The person's tap during a question --------------------------------------------------------------------------
function toast(s, L, text, b, bad) {
  const e = document.createElement("div");
  e.className = "att-toast" + (bad ? " bad" : "");
  e.textContent = text;
  e.style.left = (b ? b.cx : L.clientWidth / 2) + "px";
  e.style.top = (b ? b.y - 12 : 40) + "px";
  L.append(e);
  setTimeout(() => e.remove(), 1500);
}
function keyAt(v, s, box, e, inDepth) {
  const t = e.target;
  if (inDepth) {
    const el = t && t.closest && (t.closest(".dn-region-part[data-id]") || t.closest(".dn[data-id]"));
    return el ? { key: "node:" + el.dataset.id, el } : null;
  }
  if (isScreen(box)) {
    const id = screenPartAt(box, e);
    return id ? { key: "part:" + id, el: null } : null;
  }
  const el = t && t.closest && t.closest("[data-key]");
  if (!el || !box.contains(el) || NOT_PARTS.test(el.dataset.key)) return null;
  return { key: el.dataset.key, el };
}
export function tapAttention(v, e, inDepth) {
  const s = v.att;
  const a = s && s.cur && s.cur.ask;
  if (!a || s.found.has(a.key) || s.gaveUp.has(a.key)) return false;
  const hit = keyAt(v, s, s.box, e, inDepth);
  if (!hit) return false;
  if (e.preventDefault) e.preventDefault();
  if (e.stopImmediatePropagation) e.stopImmediatePropagation(); else if (e.stopPropagation) e.stopPropagation();
  answer(v, s, a, hit);
  return true;
}
// A tap the world page saw (world:tap): the person's answer to the question open, if one is.
export function tapWorld(v, key) {
  const s = v.att;
  const a = s && s.cur && s.cur.ask;
  if (!a || s.found.has(a.key) || s.gaveUp.has(a.key) || !s.box) return false;
  answer(v, s, a, { key, el: null });
  return true;
}
function answer(v, s, a, hit) {
  const norm = s.norm || ((k) => k);
  const LR = s.box.getBoundingClientRect(), b = rel(rectOf(v, s.box, hit.key), { left: LR.left, top: LR.top });
  const tries = (s.tries.get(a.key) || 0) + 1;
  s.tries.set(a.key, tries);
  if (norm(hit.key) === norm(a.key)) {
    s.found.set(a.key, tries);
    toast(s, s.layer, wd("att.gotit"), b, false);
    s.env.post({ type: "stage:found", view: v.body.name, key: a.key, name: a.name || nameOf(v, s.box, a.key, hit.el), tries });
  } else {
    s.flash = { key: hit.key, until: now() + 900 };
    toast(s, s.layer, wd("att.notit", { name: nameOf(v, s.box, hit.key, hit.el) }), b, true);
  }
  draw(v, s);
}
function wireTaps(v, s, box) {
  const wire = (target, inDepth) => {
    if (!target || s.wired.has(target)) return;
    s.wired.add(target);
    target.addEventListener("pointerdown", (e) => { s.down = { x: e.clientX, y: e.clientY }; }, true);
    target.addEventListener("click", (e) => {
      const d = s.down; s.down = null;
      if (d && Math.hypot((e.clientX || 0) - d.x, (e.clientY || 0) - d.y) > 6) return;   // the end of a drag, not a tap
      tapAttention(v, e, inDepth);
    }, true);
  };
  wire(box, false);
  if (isDepth(box)) {
    const doc = depthDoc(v);
    if (doc) wire(doc, true);
    else if (v.depth && v.depth.frame && !s.wired.has(v.depth.frame)) {
      s.wired.add(v.depth.frame);
      v.depth.frame.addEventListener("load", () => wireTaps(v, s, box));
    }
  }
}
