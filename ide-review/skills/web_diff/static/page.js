// The page of one diff: one file at a time, both sides edge to edge, nothing between them.
import { align, changes, follows, moved, pieces, splitLines, wordDiff } from "./rows.js";
import { inOrder, tree } from "./tree.js";
import { THEMES, readable } from "./themes.js";
import { move, copied } from "./caret.js";

const css = document.createElement("link");
css.rel = "stylesheet";
css.href = new URL("page.css", import.meta.url).href;
const styled = new Promise((done) => { css.onload = css.onerror = done; });
document.head.append(css);

const { api } = window.WebCompanion;
const el = (tag, props = {}, ...kids) => {
  const e = Object.assign(document.createElement(tag), props);
  e.append(...kids);
  return e;
};
const icon = (d) => {
  const s = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  s.setAttribute("viewBox", "0 0 16 16");
  s.setAttribute("aria-hidden", "true");
  const p = document.createElementNS("http://www.w3.org/2000/svg", "path");
  p.setAttribute("d", d);
  s.append(p);
  return s;
};
const ICON = {
  files: "M2 4h12M2 8h12M2 12h12", left: "M10 3L5 8l5 5", right: "M6 3l5 5-5 5", up: "M8 13V3M4 7l4-4 4 4", down: "M8 3v10M4 9l4 4 4-4",
  open: "M3 6l5 5 5-5", dir: "M2 4.5V12.5h12V5.5H8L6.5 3.5H2z", module: "M2 4.5V12.5h12V5.5H8L6.5 3.5H2zM9 9h3v3H9z",
  seen: "M3 8.5l3.5 3.5L13 4.5",
  drop: "M4 4l8 8M12 4l-8 8", look: "M8 2a6 6 0 1 0 0 12zM8 2a6 6 0 0 1 0 12",
  full: "M2 6V2h4M10 2h4v4M14 10v4h-4M6 14H2v-4",
};
const button = (name, title, run) => {
  const b = el("button", { type: "button", title, onclick: run }, icon(ICON[name]));
  b.setAttribute("aria-label", title);
  return b;
};

// ── what is on screen ───────────────────────────────────────────────────
const KEY = "web-diff:" + api.BASE;
const saved = (() => { try { return JSON.parse(localStorage.getItem(KEY)) || {}; } catch (_) { return {}; } })();
const save = () => { try { localStorage.setItem(KEY, JSON.stringify(saved)); } catch (_) {} };
saved.seen ||= {};
saved.closed ||= {};  // folders closed in the tree
saved.shut ||= {};  // anchor: how many messages the conversation had when it was closed
// The look belongs to the reader, so it holds for every diff.
const LOOK = "web-diff:look";
const look = { theme: "black", size: 12, ...(() => { try { return JSON.parse(localStorage.getItem(LOOK)); } catch (_) { return null; } })() };
if (!THEMES[look.theme]) look.theme = "black";
const theme = () => THEMES[look.theme];
const shades = new Map();
const shade = (colour, t = theme(), ground = "bg") => {
  const k = t.name + colour + ground;
  if (!shades.has(k)) shades.set(k, readable(colour, t, ground));
  return shades.get(k);
};
let files = [], nodes = [], versions = {}, threads = {};
let at = -1, doc = null, change = -1, asking = null, drawing = 0;
const drafts = {};
const cache = new Map();

const code = el("main", { id: "code", tabIndex: -1 });
const map = el("div", { id: "map" });
const list = el("aside", { id: "files", hidden: true });
const wide = el("div", { id: "wide", hidden: true }, document.createElement("i"));
const looks = el("aside", { id: "look", hidden: true });
const name = el("button", { type: "button", id: "name", title: "Files (⌘0)", onclick: () => toggleFiles() });
const place = el("span", { className: "count" });
const size = el("span", { className: "count" });
const spot = el("span", { className: "count" });
const source = el("span", { id: "source" });
const seen = button("seen", "Seen, next file", markSeen);
const full = button("full", "Full screen (F)", toggleFull);
const bar = el("header", { id: "bar" },
  button("files", "Files (⌘0)", () => toggleFiles()), button("left", "Previous file (←)", () => go(at - 1)), place,
  button("right", "Next file (→)", () => go(at + 1)), name, size, el("span", { className: "gap" }), source,
  button("up", "Previous change (⌥⌘↑)", () => step(-1)), spot, button("down", "Next change (⌥⌘↓)", () => step(1)),
  button("look", "Theme and size", () => toggleLook()), seen, full);

const isSeen = (f) => saved.seen[f.path] !== undefined && saved.seen[f.path] === versions[f.id];
const anchorOf = (side, line) => `${files[at].path}:${side === "l" ? "old" : "new"}:${line}`;
const parse = (anchor) => { const m = /^(.*):(old|new):(\d+)$/.exec(anchor); return m && { path: m[1], side: m[2] === "old" ? "l" : "r", line: +m[3] }; };

// ── files ───────────────────────────────────────────────────────────────
function load(i) {
  const f = files[i];
  if (!f) return null;
  const key = f.id + "@" + versions[f.id];
  if (!cache.has(key)) {
    if (cache.size > 12) cache.delete(cache.keys().next().value);
    const p = api.fetchJSON("items/" + encodeURIComponent(f.id)).then(({ body }) => prepare(body));
    p.catch(() => cache.delete(key));
    cache.set(key, p);
  }
  return cache.get(key);
}

function prepare(body) {
  const left = splitLines(body.left), right = splitLines(body.right);
  const rows = align(left.length, right.length, body.hunks);
  for (const row of rows) if (row.t === "mod") row.words = wordDiff(left[row.l - 1], right[row.r - 1]);
  const d = { ...body, left_text: body.left, right_text: body.right, left, right, rows, changes: changes(rows) };
  d.colours = {};
  return d;
}

// Both sides in the current theme's colours; done once for each theme.
function colour(d) {
  const t = theme().code;
  return d.colours[t] ||= import("./shiki/index.js")
    .then((s) => Promise.all([s.tokens(d.left_text, d.lang, t), s.tokens(d.right_text, d.lang, t)]))
    .then(([l, r]) => { d.colours[t].done = { l, r }; }, (e) => console.warn("no colours for " + d.path, e));
}

async function go(i, landing = "first") {
  if (i < 0 || i >= files.length) return;
  const mine = ++drawing;
  const next = await load(i);
  // Colours are ready in a moment for most files: wait that long so the text does not change colour under the eye.
  await Promise.race([colour(next), new Promise((done) => setTimeout(done, 250))]);
  if (mine !== drawing) return;
  at = i; doc = next; asking = null; change = -1; pos = null;
  saved.file = files[i].path;
  save();
  draw(false);
  repaint(next);
  if (landing === "last") step(-1);
  else if (doc.changes.length && files[i].status !== "A" && files[i].status !== "D") step(1);
  else { code.scrollTop = 0; wide.scrollLeft = 0; change = doc.changes.length ? 0 : -1; heads(); }
  load(i + 1);
}

function repaint(d) {
  colour(d).then(() => { if (doc === d && d.painted !== theme().code && d.colours[theme().code].done) redraw(); });
}

// ── drawing ─────────────────────────────────────────────────────────────
function paintLine(side, line, marks, ground) {
  const text = (side === "l" ? doc.left : doc.right)[line - 1];
  const all = (doc.colours[theme().code] || {}).done;
  const toks = all && all[side] && all[side][line - 1];
  const c = document.createElement("code");
  const run = document.createElement("div");
  c.append(run);
  for (const p of pieces(toks && toks.length ? toks : [{ content: text }], marks)) {
    const s = document.createElement(p.mark ? "mark" : "span");
    s.textContent = p.text;
    if (p.color) s.style.color = shade(p.color, theme(), p.mark ? ground + "Word" : ground);
    if (p.italic) s.style.fontStyle = "italic";
    if (p.bold) s.style.fontWeight = "700";
    run.append(s);
  }
  return c;
}

function sideOf(side, line, marks, ground) {
  if (!line) return el("div", { className: `side ${side} none` });
  const n = el("button", { type: "button", className: "n", textContent: line, title: "Comment", tabIndex: -1 });
  n.dataset.side = side;
  n.dataset.line = line;
  return el("div", { className: "side " + side }, n, paintLine(side, line, marks, ground));
}

function draw(keep) {
  const f = files[at];
  const top = keep ? anchorRow() : null;
  doc.painted = (doc.colours[theme().code] || {}).done ? theme().code : "";
  const one = f.status === "A" ? "r" : f.status === "D" ? "l" : "";
  code.className = one ? "one" : "";
  code.style.setProperty("--digits", String(Math.max(doc.left.length, doc.right.length)).length);
  const out = document.createDocumentFragment();
  if (doc.binary) out.append(el("div", { className: "blank", textContent: "Not text, or too large to show" }));
  const talks = placeThreads();
  doc.rows.forEach((row, i) => {
    const r = el("div", { className: "row " + row.t });
    r.dataset.i = i;
    if (one !== "r") r.append(sideOf("l", row.l, row.words && row.words.l, !one && (row.t === "del" || row.t === "mod") ? "del" : "bg"));
    if (one !== "l") r.append(sideOf("r", row.r, row.words && row.words.r, !one && (row.t === "add" || row.t === "mod") ? "add" : "bg"));
    out.append(r);
    for (const [side, line] of [["l", row.l], ["r", row.r]])
      for (const t of (line && talks.get(side + line)) || []) {
        if (!isShut(t.anchor)) out.append(talk(t));
        const n = t.messages.length && r.querySelector(`.n[data-side="${side}"]`);
        if (n) { n.classList.add("said"); n.dataset.anchor = t.anchor; n.title = "Conversation"; }
      }
  });
  code.replaceChildren(out);
  if (top) { const r = rowAt(top.i); if (r) code.scrollTop += r.getBoundingClientRect().top - top.y; }
  heads();
  drawMap();
  drawWide();
  showSpot(false);
}

const rowAt = (i) => code.querySelector(`.row[data-i="${i}"]`);
function anchorRow() {
  const edge = code.getBoundingClientRect().top;
  for (const r of code.querySelectorAll(".row")) {
    const b = r.getBoundingClientRect();
    if (b.bottom > edge) return { i: r.dataset.i, y: b.top };
  }
  return null;
}

function heads() {
  const f = files[at], cut = f.path.lastIndexOf("/") + 1;
  document.title = f.path.slice(cut);
  name.replaceChildren(el("b", { textContent: f.path.slice(cut) }), el("span", { textContent: f.path.slice(0, Math.max(0, cut - 1)) }));
  place.textContent = `${at + 1}/${files.length}`;
  size.replaceChildren(el("span", { className: "plus", textContent: "+" + f.add }), " ", el("span", { className: "minus", textContent: "−" + f.gone }));
  spot.textContent = `${change + 1}/${doc.changes.length}`;
  seen.setAttribute("aria-pressed", isSeen(f));
}

function drawMap() {
  map.replaceChildren();
  if (files[at].status !== "A" && files[at].status !== "D") {
    const h = code.scrollHeight, base = code.getBoundingClientRect().top - code.scrollTop;
    for (const from of doc.changes) {
      let to = from;
      while (to + 1 < doc.rows.length && doc.rows[to + 1].t !== "same") to++;
      const a = rowAt(from), b = rowAt(to);
      if (!a || !b) continue;
      const kinds = new Set(doc.rows.slice(from, to + 1).map((r) => r.t));
      const m = el("i", { className: kinds.size === 1 ? [...kinds][0] : "mod" });
      m.style.top = ((a.getBoundingClientRect().top - base) / h) * 100 + "%";
      m.style.height = ((b.getBoundingClientRect().bottom - a.getBoundingClientRect().top) / h) * 100 + "%";
      map.append(m);
    }
  }
  map.append(document.createElement("u"));
  drawThumb();
}
// The longest line decides how far both sides can move; one bar at the bottom moves them.
function drawWide() {
  let over = 0;
  for (const c of code.querySelectorAll(".side code")) over = Math.max(over, c.firstChild.offsetWidth - c.clientWidth);
  wide.hidden = over <= 0;
  code.style.paddingBottom = over > 0 ? "10px" : "";
  wide.firstChild.style.width = `calc(100% + ${over > 0 ? over + 16 : 0}px)`;
  slide();
}
function slide() { code.style.setProperty("--x", -(wide.hidden ? 0 : wide.scrollLeft) + "px"); }
// Brings the words that changed into view when they stand past the edge; otherwise the lines show from their start.
function reach() {
  if (wide.hidden) return;
  wide.scrollLeft = 0;
  slide();
  const m = code.querySelector(".now mark"), c = m && m.closest("code");
  if (c) {
    const past = m.getBoundingClientRect().right - c.getBoundingClientRect().right;
    if (past > 0) wide.scrollLeft = past + 80;
  }
  slide();
}
function drawThumb() {
  const u = map.querySelector("u");
  if (!u) return;
  u.hidden = code.scrollHeight <= code.clientHeight + 1;
  u.style.top = (code.scrollTop / code.scrollHeight) * 100 + "%";
  u.style.height = (code.clientHeight / code.scrollHeight) * 100 + "%";
}

// ── the cursor ──────────────────────────────────────────────────────────
// A click puts it in the code; it moves and selects as in an editor, and changes nothing. While it is there the arrow keys are its own.
let pos = null;
const caret = el("i", { className: "caret" });
const linesOfDoc = (d, side) => (side === "l" ? d.left : d.right);
const linesOf = (side) => linesOfDoc(doc, side);
const runAt = (side, line) => { const n = code.querySelector(`.n[data-side="${side}"][data-line="${line}"]`); return n && n.nextSibling.firstChild; };

// A column of a line, as a place in its text nodes; and back.
function placeOf(run, col) {
  const walk = document.createTreeWalker(run, NodeFilter.SHOW_TEXT);
  let node = null;
  while (walk.nextNode()) { node = walk.currentNode; if (col <= node.length) return [node, col]; col -= node.length; }
  return node ? [node, node.length] : [run, 0];
}
function spotOf(node, offset) {
  const at = node && (node.nodeType === 1 ? node : node.parentElement), c = at && at.closest(".side code");
  if (!c || !code.contains(c)) return null;
  const n = c.previousSibling, r = document.createRange();
  r.selectNodeContents(c);
  r.setEnd(node, offset);
  return { side: n.dataset.side, line: +n.dataset.line, col: r.toString().length };
}

function showSpot(follow = true) {
  caret.remove();
  if (!pos) return;
  const run = runAt(pos.side, pos.line);
  if (!run) { pos = null; return; }
  pos.col = Math.min(pos.col, linesOf(pos.side)[pos.line - 1].length);
  code.dataset.pick = pos.side;
  const here = placeOf(run, pos.col), r = document.createRange();
  r.setStart(...here);
  const box = here[0] === run ? null : r.getBoundingClientRect();
  const x = box ? box.left - run.getBoundingClientRect().left : 0;
  caret.style.left = x + "px";
  run.append(caret);
  for (const a of caret.getAnimations()) a.currentTime = 0;
  const other = pos.from && runAt(pos.side, pos.from.line);
  getSelection().setBaseAndExtent(...(other ? placeOf(other, pos.from.col) : here), ...here);
  if (!follow) return;
  const view = code.getBoundingClientRect(), row = run.closest(".row").getBoundingClientRect(), room = row.height * 2;
  if (row.top < view.top + room) code.scrollTop -= view.top + room - row.top;
  else if (row.bottom > view.bottom - room) code.scrollTop += row.bottom - view.bottom + room;
  if (!wide.hidden) {
    const width = run.parentElement.clientWidth;
    if (x < wide.scrollLeft + 20) wide.scrollLeft = Math.max(0, x - 60);
    else if (x > wide.scrollLeft + width - 20) wide.scrollLeft = x - width + 60;
    slide();
  }
}
// With no click yet it starts at the change on screen.
function startSpot() {
  const row = doc.rows[doc.changes[Math.max(change, 0)] ?? 0];
  if (!row) return;
  const side = row.r ? "r" : "l";
  pos = { side, line: row[side], col: 0, want: null, from: null };
  showSpot();
}
function dropSpot() { pos = null; caret.remove(); getSelection().removeAllRanges(); }

// The browser makes the selection of a click or a drag; the cursor takes it over.
function takeSelection(e) {
  const c = e.target.closest && e.target.closest(".side code"), s = getSelection();
  if (s.isCollapsed) {
    if (!c) return;
    const n = c.previousSibling, run = c.firstChild, side = n.dataset.side, line = +n.dataset.line;
    const hit = document.caretRangeFromPoint(e.clientX, e.clientY), got = hit && c.contains(hit.startContainer) && spotOf(hit.startContainer, hit.startOffset);
    const past = e.clientX >= run.getBoundingClientRect().right;
    pos = { side, line, col: past ? linesOf(side)[line - 1].length : got ? got.col : 0, want: null, from: null };
  } else {
    const from = spotOf(s.anchorNode, s.anchorOffset), to = spotOf(s.focusNode, s.focusOffset);
    if (!from || !to || from.side !== to.side) { pos = null; caret.remove(); return; }
    pos = { ...to, want: null, from: { line: from.line, col: from.col } };
  }
  showSpot(false);
}

function spotKey(e) {
  if (e.metaKey && !e.altKey && !e.ctrlKey && !e.shiftKey && e.key === "a") {
    const side = pos ? pos.side : files[at].status === "D" ? "l" : "r", lines = linesOf(side);
    if (!lines.length) return false;
    pos = { side, line: lines.length, col: lines[lines.length - 1].length, want: null, from: { line: 1, col: 0 } };
    showSpot(false);
    return true;
  }
  if (!pos) {
    if (e.metaKey || e.altKey || e.ctrlKey || e.shiftKey || (e.key !== "ArrowDown" && e.key !== "ArrowUp")) return false;
    startSpot();
    return true;
  }
  if (e.key === "Escape") { dropSpot(); return true; }
  const key = { Home: "ArrowLeft", End: "ArrowRight" }[e.key] || e.key;
  if (e.ctrlKey || !/^(Arrow(Left|Right|Up|Down)|Page(Up|Down))$/.test(key)) return false;
  const page = Math.max(1, Math.floor(code.clientHeight / code.querySelector(".row").offsetHeight) - 3);
  pos = move(linesOf(pos.side), pos, key, { shift: e.shiftKey, word: e.altKey, edge: e.metaKey || key !== e.key, page });
  showSpot();
  return true;
}

// ── moving ──────────────────────────────────────────────────────────────
// Past the last change of a file comes the first of the next one, so one key reads the whole branch.
function step(by) {
  if (!doc || (by > 0 && readOn())) return;
  const next = change < 0 && by < 0 ? doc.changes.length - 1 : change + by;
  if (next < 0 || next >= doc.changes.length) return void go(at + by, by < 0 ? "last" : "first");
  change = next;
  for (const r of code.querySelectorAll(".now")) r.classList.remove("now");
  const from = doc.changes[change];
  for (let i = from; i < doc.rows.length && doc.rows[i].t !== "same"; i++) { const r = rowAt(i); if (r) r.classList.add("now"); }
  const r = rowAt(from);
  if (r) code.scrollTop += r.getBoundingClientRect().top - code.getBoundingClientRect().top - code.clientHeight * 0.2;
  reach();
  if (pos) { pos = null; startSpot(); }
  heads();
}

// A change taller than the screen is read to its end before the next one: true when it scrolled.
function readOn() {
  if (!doc.changes.length) return false;
  if (change < 0 && files[at].status !== "A" && files[at].status !== "D") return false;
  let end = doc.changes[Math.max(change, 0)];
  while (end + 1 < doc.rows.length && doc.rows[end + 1].t !== "same") end++;
  const r = rowAt(end), view = code.getBoundingClientRect();
  if (!r || r.getBoundingClientRect().bottom <= view.bottom + 1) return false;
  const before = code.scrollTop;
  code.scrollTop += Math.min(code.clientHeight * 0.85, r.getBoundingClientRect().bottom - view.bottom + 8);
  return code.scrollTop !== before;
}

function markSeen() {
  if (!doc) return;
  const f = files[at];
  if (isSeen(f)) { delete saved.seen[f.path]; save(); return heads(); }
  saved.seen[f.path] = versions[f.id];
  save();
  const next = files.findIndex((x, i) => i > at && !isSeen(x));
  if (next > 0) go(next); else heads();
}

function toggleFull() {
  if (document.fullscreenElement) document.exitFullscreen(); else document.documentElement.requestFullscreen().catch(() => {});
}
document.addEventListener("fullscreenchange", () => {
  document.body.classList.toggle("full", !!document.fullscreenElement);
  if (doc) { drawMap(); drawWide(); }
});

// What stands before a file's name: a letter for a Java type as an IDE has it, a short sign for the rest.
const SIGN = { class: "C", interface: "I", record: "R", enum: "E", annotation: "@", json: "{}", markdown: "M↓", xml: "<>", html: "<>", vue: "V", yaml: "Y", sql: "S",
  typescript: "TS", tsx: "TS", javascript: "JS", jsx: "JS", python: "Py", css: "#", scss: "#", shellscript: "$", properties: "=" };
const ROUND = new Set(["class", "interface", "record", "enum", "annotation"]);

function toggleFiles(show = list.hidden) {
  list.hidden = !show;
  if (!show) return;
  looks.hidden = true;
  // The folders around the file on screen are open, whatever was closed before.
  const open = (nodes) => nodes.some((n) => {
    const here = n.files.some((f) => f.file === files[at]) || open(n.dirs);
    if (here) delete saved.closed[n.key];
    return here;
  });
  open(nodes);
  drawFiles();
  const cur = list.querySelector('[aria-current="true"]');
  if (cur) { cur.scrollIntoView({ block: "center" }); cur.focus(); }
}

function drawFiles() {
  const talked = new Set(Object.keys(threads).map((a) => (parse(a) || {}).path));
  const line = (cls, depth, props) => {
    const b = el("button", { type: "button", className: "line " + cls, ...props });
    b.style.setProperty("--depth", depth);
    return b;
  };
  const show = (n, depth) => {
    const shut = !!saved.closed[n.key];
    const b = line("dir" + (n.module ? " module" : "") + (inOrder([n]).every(isSeen) ? " seen" : ""), depth, { onclick: () => fold(n.key) });
    b.dataset.key = n.key;
    b.setAttribute("aria-expanded", !shut);
    b.append(icon(shut ? ICON.right : ICON.open), icon(n.module ? ICON.module : ICON.dir), el("span", { textContent: n.name }), el("small", { textContent: n.count }));
    return [b, ...(shut ? [] : [...n.dirs.flatMap((d) => show(d, depth + 1)), ...n.files.map((f) => leaf(f, depth + 1))])];
  };
  const leaf = ({ name, file: f }, depth) => {
    const i = files.indexOf(f);
    const b = line("file " + f.status + (isSeen(f) ? " seen" : ""), depth, { title: f.path, onclick: () => { toggleFiles(false); go(i); } });
    b.setAttribute("aria-current", i === at);
    b.append(icon(ICON.seen), el("i", { className: "sign " + (ROUND.has(f.kind) ? "round " : "") + f.kind, textContent: SIGN[f.kind] || "≡" }), el("span", { textContent: name }));
    if (talked.has(f.path)) b.append(el("i", { className: "dot" }));
    b.append(el("small", { className: "plus", textContent: f.add ? "+" + f.add : "" }), el("small", { className: "minus", textContent: f.gone ? "−" + f.gone : "" }));
    return b;
  };
  list.replaceChildren(...nodes.flatMap((n) => show(n, 0)));
}

function fold(key, shut = !saved.closed[key]) {
  if (shut) saved.closed[key] = 1; else delete saved.closed[key];
  save();
  const top = list.scrollTop;
  drawFiles();
  list.scrollTop = top;
  list.querySelector(`[data-key="${CSS.escape(key)}"]`).focus({ preventScroll: true });
}

// ── the look ────────────────────────────────────────────────────────────
function dress(t, to) {
  for (const k of ["bg", "ink", "dim", "lift", "line", "accent", "plus", "minus", "send", "add", "addWord", "del", "delWord"]) to.style.setProperty("--" + k, t[k]);
  to.style.colorScheme = t.scheme;
}
function wear(change) {
  Object.assign(look, change);
  if (Object.keys(change).length) try { localStorage.setItem(LOOK, JSON.stringify(look)); } catch (_) {}
  dress(theme(), document.documentElement);
  document.documentElement.style.setProperty("--size", look.size + "px");
  if (doc) { redraw(); repaint(doc); }
  if (!looks.hidden) markLook();
}
// The code's text only; the bar and the panels keep theirs. The line at the top stays there.
function resize(by) { wear({ size: Math.min(28, Math.max(8, look.size + by)) }); }
function markLook() {
  for (const b of looks.querySelectorAll(".theme")) b.setAttribute("aria-pressed", b.dataset.theme === look.theme);
  looks.querySelector(".sizes span").textContent = look.size;
}
const SAMPLE = ['return goal.text("en"); // old', "return live.get(key, 42);"];
function toggleLook(show = looks.hidden) {
  looks.hidden = !show;
  if (!show) return;
  toggleFiles(false);
  if (!looks.children.length) {
    for (const [id, t] of Object.entries(THEMES)) {
      const lines = SAMPLE.map((text, i) => {
        const c = el("code", { textContent: text });
        c.style.background = i ? t.add : t.del;
        c.style.color = shade(t.ink, t, i ? "add" : "del");
        return c;
      });
      const b = el("button", { type: "button", className: "theme", onclick: () => wear({ theme: id }) }, el("b", { textContent: t.name }), ...lines);
      b.dataset.theme = id;
      b.style.background = t.bg;
      b.style.color = t.ink;
      looks.append(b);
      import("./shiki/index.js").then((s) => s.tokens(SAMPLE.join("\n"), "java", t.code)).then((toks) => lines.forEach((c, i) =>
        c.replaceChildren(...toks[i].map((k) => { const x = el("span", { textContent: k.content }); x.style.color = shade(k.color, t, i ? "add" : "del"); return x; }))), () => {});
    }
    const less = el("button", { type: "button", textContent: "A", title: "Smaller (⌘−)", onclick: () => resize(-1) });
    const more = el("button", { type: "button", textContent: "A", title: "Bigger (⌘+)", onclick: () => resize(1) });
    less.setAttribute("aria-label", "Smaller");
    more.setAttribute("aria-label", "Bigger");
    looks.append(el("div", { className: "sizes" }, less, el("span"), more));
  }
  markLook();
}

// ── talking about a line ────────────────────────────────────────────────
function placeThreads() {
  const out = new Map();
  const put = (side, line, t) => { const k = side + line; if (!out.has(k)) out.set(k, []); out.get(k).push(t); };
  for (const [anchor, t] of Object.entries(threads)) {
    const p = parse(anchor);
    if (!p || p.path !== files[at].path || !t.messages.length) continue;
    const lines = p.side === "l" ? doc.left : doc.right;
    put(p.side, moved(lines, p.line, t.anchor_text) || Math.min(p.line, lines.length) || 1, { anchor, messages: t.messages });
  }
  if (asking && !threads[asking.anchor]) put(asking.side, asking.line, { anchor: asking.anchor, messages: [] });
  return out;
}

// Markdown as far as an answer needs it: fences, code, bold, paragraphs. Text nodes only, so nothing in it can run.
function prose(text) {
  const out = [];
  text.split(/^```.*$/m).forEach((part, i) => {
    if (i % 2) return out.push(el("pre", {}, el("code", { textContent: part.replace(/^\n|\n$/g, "") })));
    for (const para of part.split(/\n\s*\n/)) {
      if (!para.trim()) continue;
      const p = el("p");
      p.style.whiteSpace = "pre-line";
      for (const bit of para.trim().split(/(`[^`]+`|\*\*[^*]+\*\*)/)) {
        if (/^`.+`$/s.test(bit)) p.append(el("code", { textContent: bit.slice(1, -1) }));
        else if (/^\*\*.+\*\*$/s.test(bit)) p.append(el("b", { textContent: bit.slice(2, -2) }));
        else p.append(bit);
      }
      out.push(p);
    }
  });
  return out;
}

// A closed conversation opens again by itself when an answer arrives.
const isShut = (anchor) => threads[anchor] !== undefined && saved.shut[anchor] === threads[anchor].messages.length;
// Closing sends nothing and loses nothing: a sent comment stays behind its line number, an unsent text comes back with the box.
function dismiss(anchor) {
  if (threads[anchor]) { saved.shut[anchor] = threads[anchor].messages.length; save(); }
  asking = null;
  draw(true);
  code.focus({ preventScroll: true });
}

function talk({ anchor, messages }) {
  const box = el("div", { className: "talk " + parse(anchor).side });
  box.dataset.anchor = anchor;
  for (const m of messages) box.append(el("div", { className: "msg " + (m.role === "agent" ? "agent" : "user") }, ...prose(m.text)));
  if (messages.length && messages[messages.length - 1].role !== "agent") box.append(el("i", { className: "wait", title: "Waiting for the answer" }));
  const text = el("textarea", { rows: 1, value: drafts[anchor] || "", oninput: () => { drafts[anchor] = text.value; } });
  text.setAttribute("aria-label", "Comment");
  const drop = button("drop", "Close (Esc)", () => dismiss(anchor));
  drop.className = "drop";
  const say = el("form", { className: "say", onsubmit: (e) => { e.preventDefault(); send(anchor, text, say); } }, text, el("button", { type: "submit", textContent: "Send" }), drop);
  text.onkeydown = (e) => {
    if (e.key === "Enter" && !e.shiftKey && !e.isComposing) { e.preventDefault(); say.requestSubmit(); }
    if (e.key === "Escape") { e.stopPropagation(); dismiss(anchor); }
  };
  box.append(say);
  return box;
}

async function send(anchor, text, form) {
  const said = text.value.trim(), p = parse(anchor);
  if (!said) return;
  const line = (p.side === "l" ? doc.left : doc.right)[p.line - 1] || "";
  const go = form.querySelector("[type=submit]");
  go.disabled = true;
  form.classList.remove("failed");
  try {
    const { event_id } = await api.submit({ anchor, text: `${p.path}:${p.line} (${p.side === "l" ? "old" : "new"} side)\n> ${line.trim()}\n\n${said}` });
    await api.fetchJSON("threads/" + encodeURIComponent(anchor), { method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ text: said, role: "user", anchor_text: line, source_event_id: event_id + ":asked" }) });
    delete drafts[anchor];
    asking = null;
    await loadThreads();
  } catch (e) {
    console.warn("not sent", e);
    form.classList.add("failed");
    go.disabled = false;
  }
}

async function loadThreads() {
  threads = await api.fetchJSON("threads");
  if (doc) redraw();
}
// A redraw keeps the box somebody is typing in.
function redraw() {
  const box = document.activeElement && document.activeElement.closest(".talk");
  const typing = box && document.activeElement.tagName === "TEXTAREA" ? [box.dataset.anchor, document.activeElement.selectionStart] : null;
  draw(true);
  if (typing) focusBox(typing[0], typing[1]);
}
function focusBox(anchor, caret) {
  const t = code.querySelector(`.talk[data-anchor="${CSS.escape(anchor)}"] textarea`);
  if (t) { t.focus({ preventScroll: true }); if (caret !== undefined) t.setSelectionRange(caret, caret); t.scrollIntoView({ block: "nearest" }); }
}

code.addEventListener("click", (e) => {
  const n = e.target.closest(".n");
  if (!n) return;
  // The number is a switch: it opens the box of its line and closes it.
  const anchor = n.dataset.anchor || anchorOf(n.dataset.side, n.dataset.line);
  if (code.querySelector(`.talk[data-anchor="${CSS.escape(anchor)}"]`)) return dismiss(anchor);
  if (threads[anchor]) { delete saved.shut[anchor]; save(); }
  else asking = { side: n.dataset.side, line: +n.dataset.line, anchor };
  draw(true);
  focusBox(anchor);
});
let pressed = false;
code.addEventListener("pointerdown", (e) => { pressed = e.button === 0 && !e.target.closest(".n, .talk"); if (pressed) caret.remove(); });
document.addEventListener("pointerup", (e) => { if (pressed) setTimeout(() => takeSelection(e)); pressed = false; });
document.addEventListener("copy", (e) => {
  if (!pos || (document.activeElement && document.activeElement.closest("textarea"))) return;
  const s = getSelection();
  if (!s.isCollapsed && !spotOf(s.anchorNode, s.anchorOffset)) return;  // text of a conversation
  e.clipboardData.setData("text/plain", copied(linesOf(pos.side), pos));
  e.preventDefault();
});
// A selection stays on the side it starts on.
code.addEventListener("pointerdown", (e) => { const s = e.target.closest(".side"); code.dataset.pick = !s ? "" : s.classList.contains("l") ? "l" : "r"; });
code.addEventListener("scroll", drawThumb, { passive: true });
addEventListener("resize", () => { if (doc) { drawMap(); drawWide(); } });
wide.addEventListener("scroll", slide, { passive: true });
code.addEventListener("wheel", (e) => {
  if (wide.hidden || Math.abs(e.deltaX) <= Math.abs(e.deltaY) || e.target.closest(".talk")) return;
  e.preventDefault();
  wide.scrollLeft += e.deltaX;
}, { passive: false });
document.addEventListener("pointerdown", (e) => { for (const [p, shut] of [[list, toggleFiles], [looks, toggleLook]]) if (!p.hidden && !p.contains(e.target) && !bar.contains(e.target)) shut(false); });

document.addEventListener("keydown", (e) => {
  if (e.target.closest && e.target.closest("textarea")) return;
  const run = (f) => { e.preventDefault(); f(); };
  if (e.altKey && e.metaKey && e.key === "ArrowDown") return run(() => step(1));
  if (e.altKey && e.metaKey && e.key === "ArrowUp") return run(() => step(-1));
  if (e.metaKey && !e.altKey && !e.ctrlKey && (e.key === "=" || e.key === "+")) return run(() => resize(1));
  if (e.metaKey && !e.altKey && !e.ctrlKey && !e.shiftKey && e.key === "0") return run(() => toggleFiles());
  if (e.metaKey && !e.altKey && !e.ctrlKey && e.key === "-") return run(() => resize(-1));
  if (e.key === "Escape" && !looks.hidden) return run(() => toggleLook(false));
  if (e.key === "Escape" && !list.hidden) return run(() => toggleFiles(false));
  if (list.hidden && looks.hidden && doc && spotKey(e)) return e.preventDefault();
  if (e.metaKey || e.ctrlKey || e.altKey) return;
  if (!list.hidden && e.key.startsWith("Arrow")) {
    return run(() => {
      const all = [...list.querySelectorAll(".line")], i = all.indexOf(document.activeElement), on = all[i];
      const depth = (b) => +b.style.getPropertyValue("--depth");
      if (e.key === "ArrowDown" || e.key === "ArrowUp") { const to = all[i + (e.key === "ArrowDown" ? 1 : -1)]; if (to) to.focus(); return; }
      if (!on) return;
      const key = on.dataset.key;
      if (e.key === "ArrowRight") { if (key && saved.closed[key]) fold(key, false); return; }
      if (key && !saved.closed[key]) return fold(key, true);
      const up = all.slice(0, i).reverse().find((b) => depth(b) < depth(on));
      if (up) up.focus();
    });
  }
  if (e.key === "ArrowRight") return run(() => go(at + 1));
  if (e.key === "ArrowLeft") return run(() => go(at - 1));
  if (e.key === "f") return run(toggleFull);
});

// ── start, and follow what is pushed later ──────────────────────────────
let repo = "";
async function refresh() {
  const [{ body }, state] = await Promise.all([api.fetchJSON("items/__files__"), api.fetchJSON("poll")]);
  nodes = tree(body.files, repo);
  files = inOrder(nodes);  // "next file" goes down the tree
  versions = state.items;
}
let pending = null;
function follow({ kind, anchor, initial }) {
  if (initial) return;
  if (kind === "thread" || kind === "thread-deleted") return void loadThreads();
  if (kind !== "item") return;
  if (anchor === "__live__") return void beat();
  clearTimeout(pending);  // one push writes many items; one redraw answers them all
  pending = setTimeout(() => void update().catch((e) => console.warn("the files changed again while they were read", e)), 150);
}

// The files changed. What is on screen keeps its place: the lines in view, the cursor, and a comment being written.
async function update() {
  const path = files[at] && files[at].path, was = at, mine = ++drawing;
  await refresh();
  if (!files.length) return nothing();
  const same = files.findIndex((f) => f.path === path);
  if (same < 0) return void go(Math.min(Math.max(was, 0), files.length - 1));  // the file on screen has no change left
  const next = await load(same);
  await colour(next);
  if (mine !== drawing) return;
  const old = doc, top = anchorRow(), row = top && old.rows[top.i];
  const to = (side, line) => follows(side === "l" ? old.left : old.right, side === "l" ? next.left : next.right, line);
  const box = document.activeElement && document.activeElement.closest(".talk"), typing = box && [box.dataset.anchor, document.activeElement.selectionStart];
  if (pos) pos = linesOfDoc(next, pos.side).length ? { ...pos, line: to(pos.side, pos.line), from: pos.from && { ...pos.from, line: to(pos.side, pos.from.line) } } : null;
  if (asking) {
    const line = to(asking.side, asking.line), anchor = anchorOf(asking.side, line);
    if (anchor !== asking.anchor) {
      drafts[anchor] = drafts[asking.anchor];
      delete drafts[asking.anchor];
      if (typing && typing[0] === asking.anchor) typing[0] = anchor;
      asking = { ...asking, line, anchor };
    }
  }
  at = same; doc = next; change = Math.min(change, doc.changes.length - 1);
  draw(false);
  if (row) {
    const side = row.r ? "r" : "l", line = to(side, row[side]);
    const r = rowAt(doc.rows.findIndex((x) => x[side] === line));
    if (r) code.scrollTop += r.getBoundingClientRect().top - top.y;
  }
  if (typing) focusBox(...typing);
}

function nothing() {
  at = -1; doc = null; asking = null; pos = null; change = -1; drawing++;
  code.className = "";
  code.replaceChildren(el("div", { className: "blank", textContent: "No changes" }));
  for (const x of [name, place, size, spot, map]) x.replaceChildren();
  wide.hidden = true;
  document.title = repo;
}

// What is on the right: the files on disk, a pull request or a commit. The dot is green while saved files arrive by themselves.
let beats = null;
async function beat() {
  const got = await api.fetchJSON("items/__live__").catch(() => null);
  const on = got && got.body.on && Date.now() / 1000 - got.body.at < 150;
  source.classList.toggle("on", !!on);
  source.title = on ? "Live: a saved file shows here by itself" : "Not live: ask Claude to refresh this page";
  clearTimeout(beats);
  beats = setTimeout(beat, 160000);  // no beat for that long means the follower died
}
function sourceOf(meta) {
  if (meta.head === "worktree") { source.append(el("i", { className: "dot" }), "Live"); beat(); return; }
  source.append(meta.pr ? el("a", { href: meta.pr.url, target: "_blank", rel: "noopener", textContent: "#" + meta.pr.number }) : meta.head.slice(0, 8));
}

document.body.replaceChildren(el("div", { id: "edge" }), bar, code, map, wide, list, looks);
wear({});
try {
  const meta = await api.fetchJSON("items/__meta__");
  repo = meta.body.checkout.split("/").pop();
  await Promise.all([refresh(), styled]);
  if (meta.body.font) document.documentElement.style.setProperty("--code", `"${meta.body.font.replace(/["\\]/g, "")}", ui-monospace, Menlo, monospace`);
  threads = await api.fetchJSON("threads");
  sourceOf(meta.body);
  if (files.length) await go(Math.max(0, files.findIndex((f) => f.path === saved.file))); else nothing();
  code.focus({ preventScroll: true });
} catch (e) {
  console.error(e);
  code.replaceChildren(el("div", { className: "blank", textContent: "The diff did not load. Reload the page." }));
}
window.WebCompanion.init({ onDelta: follow });
