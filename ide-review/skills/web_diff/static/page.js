// The page of one diff: one file at a time, both sides edge to edge, nothing between them.
import { align, changes, foldImports, isChange, follows, moved, pieces, splitLines, wordDiff } from "./rows.js";
import { inOrder, isTest, tree } from "./tree.js";
import { THEMES, readable } from "./themes.js";
import { codeTheme, named } from "./words.js";
import { move, copied, ends } from "./caret.js";
import { prose } from "./prose.js";
import { carry, comment, editHunks, indentOf, lineDiff, merge } from "./edit.js";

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
  seen: "M3 8.5l3.5 3.5L13 4.5", copy: "M5.5 5.5h8v8h-8zM10.5 5.5v-3h-8v8h3",
  drop: "M4 4l8 8M12 4l-8 8", look: "M2 5h6M11 5h3M2 11h3M8 11h6M9.5 3.5v3M6.5 9.5v3",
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
saved.hide = { tests: false, seen: true, ...saved.hide };  // what the tree and the keys leave out
saved.closed ||= {};  // folders closed in the tree
saved.shut ||= {};  // anchor: how many messages the conversation had when it was closed
// The look belongs to the reader, so it holds for every diff.
const LOOK = "web-diff:look";
const look = { theme: "black", size: 12, numbers: true, edit: false, ...(() => { try { return JSON.parse(localStorage.getItem(LOOK)); } catch (_) { return null; } })() };
if (!THEMES[look.theme]) look.theme = "black";
const theme = () => THEMES[look.theme];
const shades = new Map();
const shade = (colour, t = theme(), ground = "bg") => {
  const k = t.name + colour + ground;
  if (!shades.has(k)) shades.set(k, readable(colour, t, ground));
  return shades.get(k);
};
let files = [], nodes = [], versions = {}, threads = {}, lists = {};
// A page of the files on disk shows all changes, or only the ones that are not staged; there the left side is what is staged.
const unstaged = () => saved.view === "unstaged" && !!lists.unstaged;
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
const views = el("span", { id: "views", hidden: true }, ...[["all", "All", "All changes"], ["unstaged", "Unstaged", "Only what is not staged"]].map(([view, text, title]) => {
  const b = el("button", { type: "button", title, onclick: () => void setView(view).catch((e) => console.warn(e)) }, text, el("small"));
  b.dataset.view = view;
  return b;
}));
const seen = button("seen", "Viewed, next file", markSeen);
const full = button("full", "Full screen (F)", toggleFull);
const bar = el("header", { id: "bar" },
  button("files", "Files (⌘0)", () => toggleFiles()), button("left", "Previous file (⇧⌘,)", () => go(beyond(-1))), place,
  button("right", "Next file (⇧⌘.)", () => go(beyond(1))), name, size, el("span", { className: "gap" }), views, source,
  button("up", "Previous change (⌘[)", () => step(-1)), spot, button("down", "Next change (⌘])", () => step(1)),
  button("look", "Settings (⌘,)", () => toggleLook()), seen, full);

const seenKey = (f, part = unstaged()) => (part ? "unstaged:" : "") + f.path;
const isSeen = (f, part) => saved.seen[seenKey(f, part)] !== undefined && saved.seen[seenKey(f, part)] === versions[f.id];
// Out of the tree, its counts and the keys; a link still opens it. A file with unsaved text is never out of sight.
const isOut = (f, part) => !isDirty(f.path) && ((saved.hide.tests && isTest(f.path)) || (saved.hide.seen && isSeen(f, part)));
const anchorOf = (side, line) => `${files[at].path}:${side === "r" ? "new" : unstaged() ? "staged" : "old"}:${line}`;
const parse = (anchor) => { const m = /^(.*):(old|staged|new):(\d+)$/.exec(anchor); return m && { path: m[1], name: m[2], side: m[2] === "new" ? "r" : "l", line: +m[3] }; };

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

function marksIn(rows, left, right, seen = new Map()) {
  for (const row of rows) {
    if (row.t !== "mod") continue;
    const a = left[row.l - 1], b = right[row.r - 1], k = a + "\n" + b;
    if (!seen.has(k)) seen.set(k, wordDiff(a, b));
    row.words = seen.get(k);
  }
}

function prepare(body) {
  const left = splitLines(body.left), right = splitLines(body.right);
  const rows = foldImports(align(left.length, right.length, body.hunks), left, right, body.lang);
  marksIn(rows, left, right);
  const d = { ...body, left_text: body.left, right_text: body.right, left, right, rows, changes: changes(rows) };
  d.colours = {};
  return d;
}

const tokens = async (text, lang, t = theme()) => named(await (await import("./shiki/index.js")).tokens(text, lang, codeTheme(t)), t, lang);
// Both sides in the current theme's colours; done once for each theme.
function colour(d) {
  const t = theme().code;
  return d.colours[t] ||= Promise.all([tokens(d.left_text, d.lang), tokens(d.right_text, d.lang)])
    .then(([l, r]) => { d.colours[t].done = { l, r }; }, (e) => console.warn("no colours for " + d.path, e));
}

async function go(i, landing = "first") {
  if (i < 0 || i >= files.length) return;
  const mine = ++drawing;
  const next = await open(i);
  // Colours are ready in a moment for most files: wait that long so the text does not change colour under the eye.
  await Promise.race([colour(next), new Promise((done) => setTimeout(done, 250))]);
  if (mine !== drawing) return;
  at = i; doc = next; asking = null; change = -1; pos = null;
  saved.file = files[i].path;
  save();
  draw(false);
  repaint(next);
  if (landing === "last") step(-1);
  else if (doc.changes.length && !isWhole()) step(1);
  else { code.scrollTop = 0; wide.scrollLeft = 0; change = doc.changes.length ? 0 : -1; heads(); }
  load(beyond(1));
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

// An added file is on the right alone, a deleted one on the left alone. It is read from its top: it has no changes to stop at.
const isWhole = () => !doc.conflict && (files[at].status === "A" || files[at].status === "D");
const groundOf = (row, side) => (row.t === "same" ? "bg" : side === "l" ? "del" : "add");

function draw(keep) {
  const f = files[at];
  const top = keep ? anchorRow() : null;
  doc.painted = (doc.colours[theme().code] || {}).done ? theme().code : "";
  code.style.setProperty("--digits", String(Math.max(doc.left.length, doc.right.length)).length);
  const out = document.createDocumentFragment();
  if (doc.binary) out.append(el("div", { className: "blank", textContent: "Not text, or too large to show" }));
  const talks = placeThreads();
  const talksOf = (row) => [["l", row.l], ["r", row.r]].flatMap(([side, line]) => (line && talks.get(side + line)) || []).filter((t) => !isShut(t.anchor));
  // A block of imports is one line until it is opened, or somebody talks about it.
  const opened = new Set(doc.rows.flatMap((row) => (row.fold !== undefined && (unfolded.has(f.path) || talksOf(row).length) ? [row.fold] : [])));
  doc.rows.forEach((row, i) => {
    if (row.fold === i) out.append(importsBar(opened.has(i)));
    const r = el("div", { className: "row " + (row.quiet ? "same" : row.t) + (row.fold === undefined || opened.has(row.fold) ? "" : " hid") });
    r.dataset.i = i;
    r.append(sideOf("l", row.l, row.words && row.words.l, groundOf(row, "l")));
    r.append(sideOf("r", row.r, row.words && row.words.r, groundOf(row, "r")));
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
  light();
}

const unfolded = new Set();  // files whose imports are open
function importsBar(open) {
  const b = el("button", { type: "button", className: "imports", onclick: () => { if (open) unfolded.delete(files[at].path); else unfolded.add(files[at].path); draw(true); } },
    icon(open ? ICON.open : ICON.right), "imports");
  b.setAttribute("aria-expanded", open);
  return b;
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
  const u = unsaved[f.path], dirty = isDirty(f.path);
  document.title = (dirty ? "● " : "") + f.path.slice(cut);
  keepButton.hidden = !dirty;
  keepButton.textContent = u && u.conflict ? "Keep mine" : "Save";
  keepButton.title = (u && u.failed ? "Not saved: " + u.failed : u && u.conflict ? "The disk's version is on the left, yours on the right" : "Not on the disk yet") + " (⌘S)";
  keepButton.className = u && u.failed ? "failed" : "";
  takeButton.hidden = !dirty;
  takeButton.textContent = u && u.conflict ? "Take disk" : "Discard";
  takeButton.title = "Throw the unsaved text away and show the file on the disk";
  name.replaceChildren(el("b", { textContent: f.path.slice(cut) }), el("span", { textContent: f.path.slice(0, Math.max(0, cut - 1)) }));
  const listed = inOrder(nodes), nth = listed.indexOf(f);
  place.textContent = `${nth < 0 ? "–" : nth + 1}/${listed.length}`;
  size.replaceChildren(el("span", { className: "plus", textContent: "+" + f.add }), " ", el("span", { className: "minus", textContent: "−" + f.gone }));
  spot.textContent = `${change + 1}/${doc.changes.length}`;
  seen.setAttribute("aria-pressed", isSeen(f));
}

function drawMap() {
  map.replaceChildren();
  if (!isWhole()) {
    const h = code.scrollHeight, base = code.getBoundingClientRect().top - code.scrollTop;
    for (const from of doc.changes) {
      let to = from;
      while (to + 1 < doc.rows.length && isChange(doc.rows[to + 1])) to++;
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
// A click puts it in the code; it moves and selects as in an editor. While it is there the arrow keys are its own.
let pos = null;
const caret = el("i", { className: "caret" });
const linesOfDoc = (d, side) => (side === "l" ? d.left : d.right);
const linesOf = (side) => linesOfDoc(doc, side);
const runAt = (side, line) => { const n = code.querySelector(`.n[data-side="${side}"][data-line="${line}"]`); return n && n.nextSibling.firstChild; };

const isHid = (run) => !!run && run.closest(".row").classList.contains("hid");
// The cursor steps over closed imports.
function over(spot, by) {
  for (const d of [by, -by])
    for (let line = spot.line; line >= 1 && line <= linesOf(spot.side).length; line += d)
      if (!isHid(runAt(spot.side, line))) return line === spot.line ? spot : { ...spot, line, col: Math.min(spot.want ?? 0, linesOf(spot.side)[line - 1].length) };
  return spot;
}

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

// The session can read where the reader is: the file, and the lines selected or lit, else the cursor's line.
let telling = null, told = "";
function tell() {
  clearTimeout(telling);
  telling = setTimeout(async () => {
    if (!doc || !files[at] || !api.writable || document.visibilityState !== "visible") return;
    const lit = !(pos && pos.from) && shown && shown.path === files[at].path && shown;
    const [a, b] = pos && pos.from ? ends(pos) : [pos, pos];
    // A selection that ends before the first letter of a line does not hold that line.
    const last = b && (b.line > a.line && b.col === 0 ? b.line - 1 : b.line);
    const here = JSON.stringify({ view: unstaged() ? "unstaged" : "all", path: files[at].path, side: lit ? lit.side : pos ? pos.side : "", line: lit ? lit.line : a ? a.line : 0, last: lit ? lit.last : last || 0,
      text: pos && pos.from ? copied(linesOf(pos.side), pos) : "" });
    if (here === told) return;
    told = here;
    await api.fetchJSON("items/__here__", { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ ...JSON.parse(here), at: Date.now() / 1000 }) })
      .catch((e) => { told = ""; console.warn("the session does not know the place", e); });
  }, 200);
}
function showSpot(follow = true) {
  tell();
  caret.remove();
  if (window.CSS && CSS.highlights) CSS.highlights.delete("pick");
  if (!pos) return;
  const run = runAt(pos.side, pos.line);
  if (!run) { pos = null; return; }
  if (isHid(run)) { unfolded.add(files[at].path); return draw(true); }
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
  const there = other ? placeOf(other, pos.from.col) : here;
  if (editing()) {
    // The keyboard writes into `typed`, which takes the browser's one selection: this one is painted.
    const free = [null, document.body, code, typed].includes(document.activeElement), at = caret.getBoundingClientRect();
    typed.style.left = at.left + "px";
    typed.style.top = at.top + "px";
    if (other) {
      const pick = document.createRange(), back = pos.from.line < pos.line || (pos.from.line === pos.line && pos.from.col < pos.col);
      pick.setStart(...(back ? there : here));
      pick.setEnd(...(back ? here : there));
      CSS.highlights.set("pick", new Highlight(pick));
    }
    if ((follow || free) && document.activeElement !== typed) { getSelection().removeAllRanges(); typed.focus({ preventScroll: true }); }
  } else getSelection().setBaseAndExtent(...there, ...here);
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
  pos = over({ side, line: row[side], col: 0, want: null, from: null }, 1);
  showSpot();
}
function dropSpot() { pos = null; showSpot(); getSelection().removeAllRanges(); code.focus({ preventScroll: true }); }

// The browser makes the selection of a click or a drag; the cursor takes it over.
function takeSelection(e) {
  const c = e.target.closest && e.target.closest(".side code"), s = getSelection();
  if (s.isCollapsed) {
    if (!c) return;
    const n = c.previousSibling, run = c.firstChild, side = n.dataset.side, line = +n.dataset.line;
    const hit = document.caretRangeFromPoint(e.clientX, e.clientY), got = hit && c.contains(hit.startContainer) && spotOf(hit.startContainer, hit.startOffset);
    const past = e.clientX >= run.getBoundingClientRect().right;
    pos = { side, line, col: past ? linesOf(side)[line - 1].length : got ? got.col : 0, want: null, from: null };
    if (e.shiftKey && before && before.side === side) pos.from = before.from || { line: before.line, col: before.col };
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
    if (e.metaKey || e.altKey || e.ctrlKey || e.shiftKey || !/^Arrow(Left|Right|Up|Down)$/.test(e.key)) return false;
    startSpot();
    return true;
  }
  if (e.key === "Escape") { dropSpot(); return true; }
  const key = { Home: "ArrowLeft", End: "ArrowRight" }[e.key] || e.key;
  if (e.ctrlKey || !/^(Arrow(Left|Right|Up|Down)|Page(Up|Down))$/.test(key)) return false;
  const page = Math.max(1, Math.floor(code.clientHeight / code.querySelector(".row").offsetHeight) - 3);
  const from = pos.line;
  pos = move(linesOf(pos.side), pos, key, { shift: e.shiftKey, word: e.altKey, edge: e.metaKey || key !== e.key, page });
  if (pos.line !== from) pos = over(pos, pos.line < from ? -1 : 1);
  showSpot();
  return true;
}

// ── writing ─────────────────────────────────────────────────────────────
// On a live page the right side takes what is typed. It reaches the disk with ⌘S, through live.py, and only over the content
// this page was shown; until then it is kept here, in the browser too, whatever file is on screen.
const DRAFTS = KEY + ":unsaved";
// With editing off, which is how it starts, the page shows the disk and nothing else. Text typed before is put aside, not lost.
const unsaved = (() => {
  try {
    const kept = JSON.parse(localStorage.getItem(DRAFTS)) || {};
    if (look.edit) return kept;
    if (Object.keys(kept).length) { localStorage.setItem(KEY + ":aside", JSON.stringify(kept)); localStorage.removeItem(DRAFTS); }
  } catch (_) {}
  return {};
})();
// path: what can be undone and done again. It is kept with the unsaved text, so ⌘Z still works after a reload.
const history = Object.fromEntries(Object.entries(unsaved).filter(([, u]) => u.history).map(([path, u]) => [path, u.history]));
let alive = false;
const typed = el("textarea", { id: "typed", rows: 1, spellcheck: false, autocapitalize: "off", autocomplete: "off" });
typed.setAttribute("aria-label", "Code");
const keepButton = el("button", { type: "button", id: "keep", hidden: true, onclick: () => saveFile() });
const takeButton = el("button", { type: "button", id: "take", hidden: true, textContent: "Take disk", onclick: () => takeDisk() });
source.before(keepButton, takeButton);
const isDirty = (path) => !!unsaved[path] && unsaved[path].text !== unsaved[path].was;
const editing = () => look.edit && !!pos && pos.side === "r" && !!doc && !!doc.mark && (doc.conflict || files[at].status !== "D") && (alive || !!unsaved[doc.path]) && api.writable;
const textOf = (d) => d.right.join("\n") + (d.trail ? "\n" : "");

let storing = null;
function store() {
  clearTimeout(storing);
  storing = setTimeout(storeNow, 200);
}
function storeNow() {
  storing = null;
  // The text another tab keeps stays as it is: this one writes only the files it holds.
  const out = kept();
  for (const [path, u] of Object.entries(unsaved)) {
    if (isDirty(path)) out[path] = { was: u.was, text: u.text, mark: u.mark, conflict: u.conflict, history: history[path] };
    else delete out[path];
  }
  keep(out);
}
function kept() { try { return JSON.parse(localStorage.getItem(DRAFTS)) || {}; } catch (_) { return {}; } }
function keep(out) { try { localStorage.setItem(DRAFTS, JSON.stringify(out)); } catch (e) { console.warn("the unsaved text is kept in this tab only", e); } }
function forget(path) {
  delete unsaved[path];
  delete history[path];
  const out = kept();
  delete out[path];
  keep(out);
}
// Text thrown away or saved in one tab leaves the others too, so none of them writes it back.
addEventListener("storage", (e) => {
  if (e.key !== DRAFTS) return;
  const was = JSON.parse(e.oldValue || "{}"), now = JSON.parse(e.newValue || "{}"), gone = Object.keys(was).filter((path) => !now[path] && unsaved[path] && unsaved[path].text === was[path].text);
  for (const path of gone) { delete unsaved[path]; delete history[path]; }
  if (gone.length) update().catch((err) => console.warn(err));
});
addEventListener("pagehide", () => { if (storing) storeNow(); });  // a tab with nothing new never brings back what another tab threw away

// A file as the page shows it: what the disk holds, with what was typed and not saved on top.
async function open(i) {
  const f = files[i], u = unsaved[f.path];
  if (versions[f.id] === undefined && u && u.doc) return u.doc;  // the disk has no change of this file any more; the typed one stays
  const d = await load(i);
  if (!u || !d.mark) return d;
  if (u.doc && u.from === d) return u.doc;
  if (d.right_text === u.text) { forget(f.path); return d; }
  if (d.right_text !== u.was && !u.conflict) {
    const both = merge(u.was, u.text, d.right_text);
    if (both === null) u.conflict = true;
    else { u.text = both; delete history[f.path]; }
  }
  Object.assign(u, { was: d.right_text, mark: d.mark, from: d, file: f, doc: withText(d, u.text, u.conflict) });
  if (!u.conflict) count(f, u.doc);
  store();
  if (u.again) { u.again = false; if (!u.conflict) setTimeout(() => saveFile(f.path)); }
  return u.doc;
}
function count(f, d) {
  const changed = d.rows.filter(isChange);
  f.add = changed.filter((r) => r.r).length; f.gone = changed.filter((r) => r.l).length;
  f.quiet = !changed.length && d.rows.some((r) => r.t !== "same");
}
function withText(d, text, conflict) {
  if (conflict) {
    // The disk's version on the left, the typed one on the right.
    const c = prepare({ ...d, left: d.right_text, right: text, hunks: lineDiff(splitLines(d.right_text), splitLines(text)) });
    return Object.assign(c, { conflict: true, trail: text.endsWith("\n") });
  }
  const c = { ...d, right: splitLines(text), right_text: text, trail: text.endsWith("\n") || !text, colours: {} };
  if (text === d.right_text) {
    for (const [t, was] of Object.entries(d.colours)) if (was.done) c.colours[t] = Object.assign(Promise.resolve(), { done: { l: was.done.l, r: [...was.done.r] } });
    return c;
  }
  let a = 0, b = 0;
  const [was, now] = [d.right, c.right];
  while (a < was.length && a < now.length && was[a] === now[a]) a++;
  while (b < was.length - a && b < now.length - a && was[was.length - 1 - b] === now[now.length - 1 - b]) b++;
  c.hunks = editHunks(d.hunks, d.left, now, a + 1, was.length - a - b, now.length - a - b);
  c.rows = foldImports(align(c.left.length, now.length, c.hunks), c.left, now, c.lang);
  marksIn(c.rows, c.left, now);
  c.changes = changes(c.rows);
  return c;
}

// The one way the text changes: `removed` lines from line `line` on become `lines`.
function apply(line, removed, lines, after) {
  const f = files[at];
  if (!unsaved[f.path]) {
    const from = doc;
    doc = withText(from, from.right_text, false);
    unsaved[f.path] = { was: from.right_text, text: from.right_text, mark: from.mark, from, file: f, doc };
  }
  const u = unsaved[f.path], was = doc.right.splice(line - 1, removed, ...lines);
  if (!doc.right.length) doc.right.push(""), lines = [""];
  for (const c of Object.values(doc.colours)) if (c.done && c.done.r) c.done.r.splice(line - 1, removed, ...lines.map((t, i) => (i < was.length ? carry(c.done.r[line - 1 + i], was[i], t) : null)));
  doc.hunks = editHunks(doc.hunks, doc.left, doc.right, line, removed, lines.length);
  const rows = foldImports(align(doc.left.length, doc.right.length, doc.hunks), doc.left, doc.right, doc.lang), old = doc.rows;
  marksIn(rows, doc.left, doc.right, (doc.marks ||= new Map()));
  doc.rows = rows;
  doc.changes = changes(rows);
  change = Math.min(change, doc.changes.length - 1);
  u.text = doc.right_text = textOf(doc);
  if (!doc.conflict) count(f, doc);
  pos = { side: "r", want: null, from: null, ...after };
  // Typing inside a line redraws that line alone.
  if (rows.length === old.length && rows.every((r, i) => r.t === old[i].t && r.l === old[i].l && r.r === old[i].r && r.fold === old[i].fold && r.quiet === old[i].quiet)) {
    rows.forEach((r, i) => { if (r.r >= line && r.r < line + lines.length) repaintRow(i); });
    drawWide();
    heads();
  } else draw(true);
  showSpot();
  recolour();
  store();
}
function repaintRow(i) {
  const r = rowAt(i), row = doc.rows[i];
  for (const side of ["l", "r"]) {
    const c = r && row[side] && r.querySelector(`.side.${side} code`);
    if (c) c.replaceWith(paintLine(side, row[side], row.words && row.words[side], groundOf(row, side)));
  }
}
let colouring = null;
function recolour() {
  clearTimeout(colouring);
  colouring = setTimeout(async () => {
    const d = doc, text = d.right_text, t = theme().code, r = await tokens(text, d.lang).catch(() => null);
    const has = d.colours[t] && d.colours[t].done;
    if (!r || !has || d.right_text !== text) return;
    const old = has.r;
    has.r = r;
    if (doc !== d || theme().code !== t) return;
    const look1 = (toks) => (toks || []).map((x) => x.content + "\t" + x.color + x.fontStyle).join("\n");
    d.rows.forEach((row, i) => { if (row.r && look1(old && old[row.r - 1]) !== look1(r[row.r - 1])) repaintRow(i); });
    showSpot(false);
  }, 120);
}

// `join` names a run of typing that is undone in one step.
function commit(line, removed, lines, after, join = "") {
  const h = (history[doc.path] ||= { done: [], undone: [] }), last = h.done[h.done.length - 1];
  const was = doc.right.slice(line - 1, line - 1 + removed), start = { line: pos.line, col: pos.col, from: pos.from };
  if (join && last && last.join === join && last.line === line && removed === 1 && lines.length === 1 && last.now.length === 1 && !pos.from
      && last.after.line === pos.line && last.after.col === pos.col && Date.now() - last.time < 1500) Object.assign(last, { now: lines, after, time: Date.now() });
  else h.done.push({ line, was, now: lines, before: start, after, join, time: Date.now() });
  h.undone = [];
  apply(line, removed, lines, after);
}
function undo(again) {
  const h = history[doc.path], op = h && (again ? h.undone : h.done).pop();
  if (!op) return;
  (again ? h.done : h.undone).push(op);
  op.join = "";
  if (again) apply(op.line, op.was.length, op.now, op.after); else apply(op.line, op.now.length || +(doc.right.length === 1 && !doc.right[0]), op.was, op.before);
}
function replace(a, b, text, join) {
  const parts = text.split("\n"), head = doc.right[a.line - 1].slice(0, a.col), tail = doc.right[b.line - 1].slice(b.col);
  const col = parts.length > 1 ? parts[parts.length - 1].length : a.col + text.length;
  commit(a.line, b.line - a.line + 1, (head + text + tail).split("\n"), { line: a.line + parts.length - 1, col }, join);
}
const type = (text, join) => replace(...ends(pos), text.replace(/\r\n?/g, "\n"), join);

// true: done; "type": the character is for `typed`; false: not a key of the editor.
function editKey(e) {
  if (e.metaKey && !e.altKey && !e.ctrlKey && !e.shiftKey && e.key === "s" && doc && (alive || isDirty(doc.path))) { saveFile(); return true; }
  if (!editing()) return false;
  if (e.isComposing || e.keyCode === 229) return "type";
  const [a, b] = ends(pos), cmd = e.metaKey && !e.altKey && !e.ctrlKey, plain = !e.metaKey && !e.altKey && !e.ctrlKey, line = doc.right[pos.line - 1];
  if (cmd && e.key.toLowerCase() === "z") { undo(e.shiftKey); return true; }
  if (cmd && e.key === "/") {
    const now = comment(doc.right.slice(a.line - 1, b.line), doc.lang);
    if (now) {
      const by = (n, col) => Math.max(0, col + now[n - a.line].length - doc.right[n - 1].length);
      commit(a.line, now.length, now, { line: pos.line, col: by(pos.line, pos.col), from: pos.from && { line: pos.from.line, col: by(pos.from.line, pos.from.col) } });
    }
    return true;
  }
  if (e.key === "Backspace" || e.key === "Delete") {
    if (cmd && e.key === "Backspace") {
      const n = b.line - a.line + 1, to = Math.min(a.line, Math.max(1, doc.right.length - n));
      commit(a.line, n, [], { line: to, col: 0 });
    } else if (pos.from) replace(a, b, "");
    else {
      const back = e.key === "Backspace", unit = indentOf(doc.right).length;
      let to = move(doc.right, pos, back ? "ArrowLeft" : "ArrowRight", { word: e.altKey });
      if (back && !e.altKey && pos.col > 1 && !line.slice(0, pos.col).trim() && line[0] === " ") to = { line: pos.line, col: Math.floor((pos.col - 1) / unit) * unit };
      if (to.line !== pos.line || to.col !== pos.col) replace(...(back ? [to, pos] : [pos, to]), "", e.altKey ? "" : "rub");
    }
    return true;
  }
  if (e.key === "Enter" && !e.metaKey && !e.ctrlKey) {
    const head = doc.right[a.line - 1].slice(0, a.col), deeper = /[{([]\s*$/.test(head) || (/^(yaml|python)$/.test(doc.lang) && /:\s*$/.test(head));
    type("\n" + /^\s*/.exec(head)[0] + (deeper ? indentOf(doc.right) : ""));
    return true;
  }
  if (e.key === "Tab" && plain) {
    const unit = indentOf(doc.right);
    if (!e.shiftKey && a.line === b.line) { type(unit === "\t" ? unit : " ".repeat(unit.length - (a.col % unit.length))); return true; }
    const now = doc.right.slice(a.line - 1, b.line).map((l) => (e.shiftKey ? l.replace(unit === "\t" ? /^\t/ : new RegExp(`^ {1,${unit.length}}`), "") : l && unit + l));
    const by = (n, col) => Math.max(0, col + now[n - a.line].length - doc.right[n - 1].length);
    commit(a.line, now.length, now, { line: pos.line, col: by(pos.line, pos.col), from: pos.from && { line: pos.from.line, col: by(pos.from.line, pos.from.col) } });
    return true;
  }
  if (e.metaKey || e.ctrlKey || e.key === "Escape" || (e.key.length > 1 && e.key !== "Dead")) return false;
  if (document.activeElement !== typed) typed.focus({ preventScroll: true });
  return "type";
}
function written() {
  const text = typed.value;
  typed.value = "";
  if (text && editing()) type(text, /^\w$/.test(text) ? "word" : text.length === 1 ? "sign" : "");
}
typed.addEventListener("input", (e) => { if (!e.isComposing) written(); });
typed.addEventListener("compositionend", () => setTimeout(written));
typed.addEventListener("paste", (e) => { e.preventDefault(); const text = e.clipboardData.getData("text/plain"); if (text && editing()) type(text); });
document.addEventListener("cut", (e) => {
  if (!editing() || document.activeElement !== typed) return;
  e.clipboardData.setData("text/plain", copied(doc.right, pos));
  e.preventDefault();
  const [a, b] = ends(pos);
  if (pos.from) replace(a, b, ""); else commit(pos.line, 1, [], { line: Math.min(pos.line, Math.max(1, doc.right.length - 1)), col: 0 });
});

// ── to the disk ─────────────────────────────────────────────────────────
let waiting = null;  // the save under way: {nonce, done}
async function saveFile(path = doc && doc.path) {
  const u = unsaved[path];
  if (!u || !isDirty(path) || waiting) return;
  const nonce = Math.random().toString(36).slice(2), text = u.text;
  u.failed = "";
  heads();
  const answer = await new Promise(async (done) => {
    waiting = { nonce, done };
    setTimeout(() => done({ ok: false, why: "nothing answers" }), 6000);
    try {
      await api.fetchJSON("items/__edit__", { method: "PUT", headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ path, mark: u.mark, text, nonce, at: Date.now() / 1000 }) });
    } catch (e) { done({ ok: false, why: String(e.message || e) }); }
  });
  waiting = null;
  if (answer.ok) Object.assign(u, { was: text, mark: answer.mark, conflict: false });
  else if (answer.why === "changed") {
    // The new content of the disk is on its way here; when both changes fit together the save goes on by itself.
    if (files.some((f) => f.path === path && versions[f.id] !== undefined)) { u.again = true; update().catch(() => {}); }
    else { u.mark = answer.mark; u.conflict = true; u.failed = "The file changed on the disk"; }
  } else { u.failed = answer.why; if (answer.why === "nothing answers") quiet(); }
  store();
  if (doc) heads();
}
async function savedNow() {
  const got = await api.fetchJSON("items/__saved__").catch(() => null);
  if (got && waiting && got.body.nonce === waiting.nonce) waiting.done(got.body);
}
function takeDisk() {
  forget(doc.path);
  update().catch((e) => console.warn(e));
}

// ── moving ──────────────────────────────────────────────────────────────
// Past the last change of a file comes the first of the next one, so one key reads the whole branch.
// The next file with something to read: one that is hidden or viewed, or whose imports alone changed, is passed over.
function beyond(by) {
  let i = at + by;
  while (files[i] && !toRead(files[i])) i += by;
  return i;
}
const toRead = (f) => !f.quiet && !isSeen(f) && !isOut(f);
// The first file to read from this place on, else from the top, else the place itself.
function nearest(i) {
  const next = files.findIndex((f, k) => k >= i && toRead(f)), first = files.findIndex(toRead);
  return next >= 0 ? next : first >= 0 ? first : i;
}
function step(by) {
  if (!doc || (by > 0 && readOn())) return;
  const next = change < 0 && by < 0 ? doc.changes.length - 1 : change + by;
  if (next < 0 || next >= doc.changes.length) return void go(beyond(by), by < 0 ? "last" : "first");
  change = next;
  for (const r of code.querySelectorAll(".now")) r.classList.remove("now");
  const from = doc.changes[change];
  for (let i = from; i < doc.rows.length && isChange(doc.rows[i]); i++) { const r = rowAt(i); if (r) r.classList.add("now"); }
  const r = rowAt(from);
  if (r) code.scrollTop += r.getBoundingClientRect().top - code.getBoundingClientRect().top - code.clientHeight * 0.2;
  reach();
  if (pos) { pos = null; startSpot(); }
  heads();
}

// A change taller than the screen is read to its end before the next one: true when it scrolled.
function readOn() {
  if (!doc.changes.length) return false;
  if (change < 0 && !isWhole()) return false;
  let end = doc.changes[Math.max(change, 0)];
  while (end + 1 < doc.rows.length && isChange(doc.rows[end + 1])) end++;
  const r = rowAt(end), view = code.getBoundingClientRect();
  if (!r || r.getBoundingClientRect().bottom <= view.bottom + 1) return false;
  const before = code.scrollTop;
  code.scrollTop += Math.min(code.clientHeight * 0.85, r.getBoundingClientRect().bottom - view.bottom + 8);
  return code.scrollTop !== before;
}

function markSeen() {
  if (!doc) return;
  const f = files[at];
  const was = isSeen(f), next = nearest(at + 1);
  setSeen(f, !was);
  if (!was && files[next] && files[next] !== f) go(next);
}
function setSeen(f, on) {
  if (on) saved.seen[seenKey(f)] = versions[f.id]; else delete saved.seen[seenKey(f)];
  arrange();
}
// The marks taken off all at once, until the settings close: one click puts them back.
let unmarked = null;
function unmarkAll() {
  [saved.seen, unmarked] = unmarked ? [{ ...unmarked, ...saved.seen }, null] : [{}, saved.seen];
  arrange();
}
function hide(change) {
  Object.assign(saved.hide, change);
  arrange();
  if (files[at] && isOut(files[at])) { const next = nearest(at); if (next !== at && files[next]) go(next); }
}
// The tree, its counts and the switches, after a mark or a switch changed.
function arrange() {
  save();
  nodes = tree(files.filter((f) => !isOut(f)), repo);
  for (const b of views.children) {
    const part = b.dataset.view === "unstaged";
    b.lastChild.textContent = ((part ? lists.unstaged : lists.files) || []).filter((f) => !isOut(f, part)).length;
    b.setAttribute("aria-pressed", part === unstaged());
  }
  if (!list.hidden) { const top = list.scrollTop; drawFiles(); list.scrollTop = top; }
  if (!looks.hidden) markLook();
  if (doc && files[at]) heads();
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
  // The folders around the file on screen are open, whatever was closed before.
  const open = (nodes) => nodes.some((n) => {
    const here = n.files.some((f) => f.file === files[at]) || open(n.dirs);
    if (here) delete saved.closed[n.key];
    return here;
  });
  open(nodes);
  drawFiles();
  const cur = list.querySelector('[aria-current="true"]');
  if (cur) { cur.scrollIntoView({ block: "center" }); cur.focus(); } else (list.querySelector(".line") || list.querySelector("button")).focus();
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
    const b = line("file " + f.status + (isSeen(f) ? " seen" : "") + (f.quiet ? " quiet" : ""), depth, { title: f.path, onclick: () => { toggleFiles(false); go(i); } });
    b.setAttribute("aria-current", i === at);
    const tick = el("span", { className: "tickbox", title: isSeen(f) ? "Not viewed" : "Viewed", onclick: (e) => { e.stopPropagation(); setSeen(f, !isSeen(f)); } }, icon(ICON.seen));
    b.append(tick, el("i", { className: "sign " + (ROUND.has(f.kind) ? "round " : "") + f.kind, textContent: SIGN[f.kind] || "≡" }), el("span", { textContent: name }));
    if (isDirty(f.path)) b.classList.add("unsaved");
    if (talked.has(f.path)) b.append(el("i", { className: "dot" }));
    b.append(el("small", { className: "plus", textContent: f.add ? "+" + f.add : "" }), el("small", { className: "minus", textContent: f.gone ? "−" + f.gone : "" }));
    return b;
  };
  const chip = (key, text) => {
    const b = el("button", { type: "button", onclick: () => { hide({ [key]: !saved.hide[key] }); list.querySelector(`[data-hide="${key}"]`).focus(); } }, text, el("small", { textContent: left(key) }));
    b.dataset.hide = key;
    b.setAttribute("aria-pressed", saved.hide[key]);
    return b;
  };
  list.replaceChildren(el("div", { className: "chips" }, chip("tests", "Hide tests"), chip("seen", "Hide viewed")), ...nodes.flatMap((n) => show(n, 0)));
}

// How many files a switch is about.
const left = (key) => files.filter((f) => (key === "tests" ? isTest(f.path) : isSeen(f))).length;

function fold(key, shut = !saved.closed[key]) {
  if (shut) saved.closed[key] = 1; else delete saved.closed[key];
  save();
  const top = list.scrollTop;
  drawFiles();
  list.scrollTop = top;
  list.querySelector(`[data-key="${CSS.escape(key)}"]`).focus({ preventScroll: true });
}

// ── the settings ────────────────────────────────────────────────────────────
function dress(t, to) {
  for (const k of ["bg", "ink", "dim", "lift", "line", "accent", "plus", "minus", "send", "add", "addWord", "del", "delWord"]) to.style.setProperty("--" + k, t[k]);
  to.style.colorScheme = t.scheme;
}
function wear(change) {
  Object.assign(look, change);
  if (Object.keys(change).length) try { localStorage.setItem(LOOK, JSON.stringify(look)); } catch (_) {}
  dress(theme(), document.documentElement);
  document.documentElement.style.setProperty("--size", look.size + "px");
  document.body.classList.toggle("bare", !look.numbers);
  if (doc) { redraw(); repaint(doc); }
  if (!looks.hidden) markLook();
}
// The code's text only; the bar and the panels keep theirs. The line at the top stays there.
function resize(by) { wear({ size: Math.min(28, Math.max(8, look.size + by)) }); }
function markLook() {
  for (const b of looks.querySelectorAll(".theme")) b.setAttribute("aria-pressed", b.dataset.theme === look.theme);
  looks.querySelector(".sizes b").textContent = look.size;
  const on = { tests: saved.hide.tests, seen: saved.hide.seen, numbers: look.numbers, edit: look.edit };
  for (const b of looks.querySelectorAll("[role=switch]")) b.setAttribute("aria-checked", on[b.dataset.set]);
  for (const key of ["tests", "seen"]) looks.querySelector(`[data-set="${key}"] small`).textContent = left(key);
  const back = looks.querySelector(".unmark");
  back.textContent = unmarked ? "Undo" : "Unmark all viewed";
  back.disabled = !unmarked && !Object.keys(saved.seen).length;
}
const KEYS = [["File tree", "⌘0"], ["Settings", "⌘,"], ["Previous, next change", "⌘[ ⌘]"], ["Previous, next file", "⇧⌘, ⇧⌘."], ["Save", "⌘S"], ["Full screen", "F"]];
const SAMPLE = ['return goal.text("en"); // old', "return live.get(key, 42);"];
function toggleLook(show = looks.hidden) {
  looks.hidden = !show;
  unmarked = null;
  if (!show) return void code.focus({ preventScroll: true });
  if (!looks.children.length) {
    const themes = el("div", { className: "themes" });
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
      themes.append(b);
      tokens(SAMPLE.join("\n"), "java", t).then((toks) => lines.forEach((c, i) =>
        c.replaceChildren(...toks[i].map((k) => { const x = el("span", { textContent: k.content }); x.style.color = shade(k.color, t, i ? "add" : "del"); return x; }))), () => {});
    }
    const less = el("button", { type: "button", textContent: "A", title: "Smaller (⌘−)", onclick: () => resize(-1) });
    const more = el("button", { type: "button", textContent: "A", title: "Bigger (⌘+)", onclick: () => resize(1) });
    less.setAttribute("aria-label", "Smaller");
    more.setAttribute("aria-label", "Bigger");
    const turn = (key, text, keys, run, count) => {
      const b = el("button", { type: "button", className: "set", onclick: run }, el("span", { textContent: text }), ...(count ? [el("small")] : []), el("kbd", { textContent: keys }), el("i"));
      b.dataset.set = key;
      b.setAttribute("role", "switch");
      return b;
    };
    looks.append(
      el("section", {},
        turn("tests", "Hide tests", "⇧⌘U", () => hide({ tests: !saved.hide.tests }), true),
        turn("seen", "Hide viewed", "⇧⌘E", () => hide({ seen: !saved.hide.seen }), true),
        el("button", { type: "button", className: "unmark", onclick: unmarkAll })),
      el("section", {},
        turn("numbers", "Line numbers", "⇧⌘L", () => wear({ numbers: !look.numbers })),
        turn("edit", "Editing", "", () => {
          wear({ edit: !look.edit });
          if (!look.edit) { leave(); location.reload(); }  // back to what the disk holds
        }),
        el("div", { className: "set sizes" }, el("span", { textContent: "Text size" }), el("kbd", { textContent: "⌘− ⌘+" }), less, el("b"), more)),
      el("section", {}, ...KEYS.map(([text, keys]) => el("div", { className: "set" }, el("span", { textContent: text }), el("kbd", { textContent: keys })))),
      themes);
  }
  markLook();
  looks.querySelector("button").focus({ preventScroll: true });
}

// ── talking about a line ────────────────────────────────────────────────
function placeThreads() {
  const out = new Map();
  const put = (side, line, t) => { const k = side + line; if (!out.has(k)) out.set(k, []); out.get(k).push(t); };
  for (const [anchor, t] of Object.entries(threads)) {
    const p = parse(anchor);
    if (!p || p.path !== files[at].path || !t.messages.length || (p.side === "l" && (p.name === "staged") !== unstaged())) continue;
    const lines = p.side === "l" ? doc.left : doc.right;
    put(p.side, moved(lines, p.line, t.anchor_text) || Math.min(p.line, lines.length) || 1, { anchor, messages: t.messages });
  }
  if (asking && !threads[asking.anchor]) put(asking.side, asking.line, { anchor: asking.anchor, messages: [] });
  return out;
}

// Code in a message, in the theme's colours. The colours are kept, so a redraw does not flicker.
const painted = new Map();
function block(text, lang, marks) {
  const t = theme(), key = t.code + "\0" + lang + "\0" + text, lines = text.split("\n");
  const inner = el("code"), copy = button("copy", "Copy", () => navigator.clipboard.writeText(text).then(() => {
    copy.replaceChildren(icon(ICON.seen));
    setTimeout(() => copy.replaceChildren(icon(ICON.copy)), 1200);
  }));
  copy.className = "copy";
  const paint = (tokens) => inner.replaceChildren(...lines.map((line, i) => {
    const row = el("div", { className: marks[i] || "" }), toks = tokens && tokens[i];
    for (const k of toks && toks.length ? toks : [{ content: line }]) {
      const s = el("span", { textContent: k.content });
      if (k.color) s.style.color = shade(k.color, t, marks[i] || "bg");
      row.append(s);
    }
    return row;
  }));
  paint(painted.get(key));
  if (lang && !painted.has(key)) tokens(text, NICK[lang] || lang, t).then((tokens) => {
    if (painted.size > 200) painted.clear();
    painted.set(key, tokens);
    paint(tokens);
  }).catch((e) => console.warn("no colours for a message", e));
  return el("div", { className: "block" }, el("pre", {}, inner), copy);
}
const NICK = { js: "javascript", ts: "typescript", py: "python", yml: "yaml", sh: "shellscript", bash: "shellscript", zsh: "shellscript", shell: "shellscript", kt: "kotlin", dockerfile: "docker", md: "markdown" };

// The address may name a place, as #Name.java:42, #Name.java:42-50 or #src/Name.java:42.
function linked() {
  const [, name, line, last] = decodeURIComponent(location.hash).match(/^#(.+?)(?::(\d+)(?:-(\d+))?)?~?$/) || [];
  const i = name ? files.findIndex((f) => f.path === name || f.path.endsWith("/" + name)) : -1;
  return i < 0 ? null : [i, Number(line) || 1, Number(last) || 0];
}
async function toLink() {
  if (!linked() && unstaged() && location.hash) await setView("all");
  if (linked()) await openAt(...linked());
  return !!linked();
}
// Lines that Claude points at. They stay lit until the reader clicks in the code or Claude points somewhere else.
let shown = null;
function light() {
  tell();
  for (const e of code.querySelectorAll(".lit")) e.classList.remove("lit", "top", "end");
  if (!shown || !files[at] || shown.path !== files[at].path) return;
  for (let line = shown.line; line <= shown.last; line++) {
    const run = runAt(shown.side, line), side = run && run.closest(".side");
    if (!side) continue;
    side.classList.add("lit");
    if (line === shown.line) side.classList.add("top");
    if (line === shown.last) side.classList.add("end");
  }
}
// A link clicked outside the browser opens a new tab. That tab takes over, and the ones that showed this diff close, so one
// stays, in front. A tab with something unsent or unsaved stays; so does one the browser will not let close (it has a past).
const tabs = new BroadcastChannel(KEY);
tabs.onmessage = () => {
  const busy = waiting || Object.keys(unsaved).some(isDirty) || Object.values(drafts).some((t) => t && t.trim());
  if (!busy && window.history.length === 1) { leave(); window.close(); }
};

// Chrome keeps ⌘W for itself, so the page asks before its tab closes. A reload and a tab that hands over do not ask.
let leaving = false;
function leave() {
  leaving = true;
  setTimeout(() => { leaving = false; }, 1000);
}
window.addEventListener("beforeunload", (e) => { if (!leaving) e.preventDefault(); });

async function pointed() {
  const { path, side, line, last } = (await api.fetchJSON("items/__point__")).body;
  // The old side, and a file with nothing unstaged, are only among all changes.
  if (unstaged() && (side === "l" || !files.some((f) => f.path === path))) await setView("all");
  const i = files.findIndex((f) => f.path === path);
  if (i < 0) return;
  await openAt(i, line, last, side);
  told = "";  // whoever pointed waits to hear that the page moved, also when it stood there already
  tell();
}

// Opens a file with the cursor on a line, and lights the lines up to `last` when there is one.
async function openAt(i, line, last = 0, side = files[i].status === "D" ? "l" : "r") {
  if (i !== at) await go(i);
  if (i !== at || !line) return;
  const lines = linesOf(side).length;
  if (!lines) return;
  pos = { side, line: Math.min(line, lines), col: 0 };
  code.focus({ preventScroll: true });
  showSpot();
  shown = last ? { path: files[i].path, side, line: pos.line, last: Math.min(Math.max(last, line), lines) } : null;
  light();
  const run = runAt(side, pos.line);
  if (run) code.scrollTop += run.getBoundingClientRect().top - code.getBoundingClientRect().top - code.clientHeight / 4;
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
  const box = el("div", { className: "talk " + parse(anchor).side }), flow = el("div", { className: "flow" });
  box.dataset.anchor = anchor;
  const text = el("textarea", { rows: 1, value: drafts[anchor] || "", placeholder: messages.length ? "Reply" : "Comment" });
  text.setAttribute("aria-label", "Comment");
  const go = button("up", "Send (Enter)", null);
  go.type = "submit";
  const ready = () => { go.disabled = !text.value.trim(); };
  text.oninput = () => { drafts[anchor] = text.value; ready(); };
  ready();
  const say = el("form", { className: "say", onsubmit: (e) => { e.preventDefault(); send(anchor, text.value, say); } }, text, go);
  const paths = files.map((f) => f.path);
  messages.forEach((m, i) => {
    const agent = m.role === "agent", last = i === messages.length - 1;
    const msg = el("div", { className: "msg " + (agent ? "agent" : "user") },
      ...prose(m.text, { el, paths, open: (i, line) => openAt(i, line), code: block, choose: agent && last ? (c) => send(anchor, c, say) : null }));
    if (m.ts) msg.title = new Date(m.ts * 1000).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
    flow.append(msg);
  });
  if (messages.length && messages[messages.length - 1].role !== "agent") {
    const wait = el("div", { className: "wait" }, el("i"), el("i"), el("i"));
    wait.setAttribute("role", "status");
    wait.setAttribute("aria-label", "Waiting for the answer");
    flow.append(wait);
  }
  const drop = button("drop", "Close (Esc)", () => dismiss(anchor));
  drop.className = "drop";
  text.onkeydown = (e) => {
    if (e.key === "Enter" && !e.shiftKey && !e.isComposing) { e.preventDefault(); say.requestSubmit(); }
    if (e.key === "Escape") { e.stopPropagation(); dismiss(anchor); }
  };
  flow.append(say);
  box.append(flow, drop);
  return box;
}

async function send(anchor, text, form) {
  const said = text.trim(), p = parse(anchor);
  if (!said || form.dataset.busy) return;
  form.dataset.busy = "1";
  const line = (p.side === "l" ? doc.left : doc.right)[p.line - 1] || "";
  const go = form.querySelector("[type=submit]");
  go.disabled = true;
  form.classList.remove("failed");
  try {
    const { event_id } = await api.submit({ anchor, text: `${p.path}:${p.line} (${p.name} side)\n> ${line.trim()}\n\n${said}` });
    await api.fetchJSON("threads/" + encodeURIComponent(anchor), { method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ text: said, role: "user", anchor_text: line, source_event_id: event_id + ":asked" }) });
    delete drafts[anchor];
    asking = null;
    await loadThreads();
  } catch (e) {
    console.warn("not sent", e);
    form.classList.add("failed");
    delete form.dataset.busy;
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
let pressed = false, before = null;
code.addEventListener("pointerdown", (e) => { pressed = e.button === 0 && !e.target.closest(".n, .talk"); if (pressed) { before = pos; caret.remove(); if (shown) { shown = null; light(); } } });
document.addEventListener("pointerup", (e) => { if (pressed) setTimeout(() => takeSelection(e)); pressed = false; });
document.addEventListener("copy", (e) => {
  if (!pos || (document.activeElement && document.activeElement.closest("textarea:not(#typed)"))) return;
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
document.addEventListener("pointerdown", (e) => { if ([list, looks, bar].some((p) => p.contains(e.target))) return; if (!list.hidden) toggleFiles(false); if (!looks.hidden) toggleLook(false); });

document.addEventListener("keydown", (e) => {
  const run = (f) => { e.preventDefault(); f(); };
  // By place on the keyboard, so they hold in every layout. ⌘ and Shift with the brackets is Chrome's own change of tab.
  if (e.metaKey && !e.altKey && !e.ctrlKey && !e.shiftKey && /^Bracket(Left|Right)$/.test(e.code)) return run(() => step(e.code === "BracketRight" ? 1 : -1));
  if (e.metaKey && !e.altKey && !e.ctrlKey && e.shiftKey && /^(Comma|Period)$/.test(e.code)) return run(() => go(beyond(e.code === "Period" ? 1 : -1)));
  if (e.metaKey && !e.altKey && !e.ctrlKey && !e.shiftKey && e.code === "Comma") return run(() => toggleLook());
  if (e.metaKey && !e.altKey && !e.ctrlKey && e.shiftKey && e.key.toLowerCase() === "u") return run(() => hide({ tests: !saved.hide.tests }));
  if (e.metaKey && !e.altKey && !e.ctrlKey && e.shiftKey && e.key.toLowerCase() === "e") return run(() => hide({ seen: !saved.hide.seen }));
  if (e.target.closest && e.target.closest("textarea:not(#typed)")) return;
  if (e.metaKey && (e.key === "r" || e.key === "R")) return leave();
  // With no cursor Chrome takes ⌘← as Back and leaves the page.
  if (e.metaKey && !e.altKey && !e.ctrlKey && /^Arrow(Left|Right)$/.test(e.key) && (!pos || !list.hidden || !looks.hidden)) return e.preventDefault();
  if (e.metaKey && !e.altKey && !e.ctrlKey && (e.key === "=" || e.key === "+")) return run(() => resize(1));
  if (e.metaKey && e.shiftKey && !e.altKey && !e.ctrlKey && e.key.toLowerCase() === "l") return run(() => wear({ numbers: !look.numbers }));
  if (e.metaKey && !e.altKey && !e.ctrlKey && !e.shiftKey && e.key === "0") return run(() => toggleFiles());
  if (e.metaKey && !e.altKey && !e.ctrlKey && e.key === "-") return run(() => resize(-1));
  if (e.key === "Escape" && !looks.hidden) return run(() => toggleLook(false));
  if (e.key === "Escape" && !list.hidden) return run(() => toggleFiles(false));
  if (list.hidden && looks.hidden && doc) {
    const done = editKey(e);
    if (done === "type") return;
    if (done || spotKey(e)) return e.preventDefault();
    if (editing()) return;  // no key of the page fires while the cursor writes
  }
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
  if (e.key === "f") return run(toggleFull);
});

// ── start, and follow what is pushed later ──────────────────────────────
let repo = "";
async function refresh() {
  const [{ body }, state] = await Promise.all([api.fetchJSON("items/__files__"), api.fetchJSON("poll")]);
  lists = body;
  const shownFiles = unstaged() ? body.unstaged : body.files;
  // A file with text that is not saved stays, also when the disk has no change of it any more.
  for (const [path, u] of Object.entries(unsaved)) if (isDirty(path) && u.file && u.doc && !shownFiles.some((f) => f.path === path)) shownFiles.push(u.file);
  views.hidden = !body.unstaged;
  versions = state.items;
  const on = files[at];
  files = inOrder(tree(shownFiles, repo));  // "next file" goes down the tree
  at = on ? files.findIndex((f) => f.path === on.path) : -1;
  arrange();
}
let pending = null;
function follow({ kind, anchor, initial }) {
  if (initial) return;
  if (kind === "thread" || kind === "thread-deleted") return void loadThreads();
  if (kind !== "item") return;
  if (anchor === "__live__") return void beat();
  if (anchor === "__edit__" || anchor === "__here__") return;
  if (anchor === "__point__") return void pointed().catch((e) => console.warn("the place was not shown", e));
  if (anchor === "__saved__") return void savedNow();
  clearTimeout(pending);  // one push writes many items; one redraw answers them all
  pending = setTimeout(() => void update().catch((e) => console.warn("the files changed again while they were read", e)), 150);
}

// The files changed. What is on screen keeps its place: the lines in view, the cursor, and a comment being written.
async function update() {
  const path = files[at] && files[at].path, was = at, mine = ++drawing;
  await refresh();
  if (!files.length) return nothing();
  const same = files.findIndex((f) => f.path === path);
  if (same < 0) return void go(nearest(Math.min(Math.max(was, 0), files.length - 1)));  // the file on screen has no change left
  const next = await open(same);
  if (next === doc) { at = same; return heads(); }
  await colour(next);
  if (mine !== drawing) return;
  if (next.right_text !== doc.right_text) delete history[path];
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
  if (shown && shown.path === path) shown = { ...shown, line: to(shown.side, shown.line), last: to(shown.side, shown.last) };
  at = same; doc = next; change = Math.min(change, doc.changes.length - 1);
  draw(false);
  if (row) {
    const side = row.r ? "r" : "l", line = to(side, row[side]);
    const r = rowAt(doc.rows.findIndex((x) => x[side] === line));
    if (r) code.scrollTop += r.getBoundingClientRect().top - top.y;
  }
  if (typing) focusBox(...typing);
}

// Both views show the same files on disk on the right, so the lines in view stay where they are.
async function setView(view) {
  if ((view === "unstaged") === unstaged()) return;
  saved.view = view;
  save();
  asking = null;
  const there = files[at] && (unstaged() ? lists.unstaged : lists.files).some((f) => f.path === files[at].path);
  if (!there) at = -1;
  await update();
  if (!there || !doc) return;
  // The next change is the first one from the top of the screen on.
  const top = anchorRow();
  change = top ? doc.changes.filter((i) => i < +top.i).length - 1 : -1;
  heads();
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
function quiet() {
  alive = false;
  source.classList.remove("on");
  source.title = "Not live: ask Claude to refresh this page";
}
async function beat() {
  const got = await api.fetchJSON("items/__live__").catch(() => null);
  const on = got && got.body.on && Date.now() / 1000 - got.body.at < 150;
  if (!on) quiet();
  alive = !!on;
  if (alive) { source.classList.add("on"); source.title = "Live: a saved file shows here by itself"; }
  if (doc) showSpot(false);
  clearTimeout(beats);
  beats = setTimeout(beat, 160000);  // no beat for that long means the follower died
}
function sourceOf(meta) {
  if (meta.head === "worktree") { source.append(el("i", { className: "dot" }), "Live"); beat(); return; }
  source.append(meta.pr ? el("a", { href: meta.pr.url, target: "_blank", rel: "noopener", textContent: "#" + meta.pr.number }) : meta.head.slice(0, 8));
}

document.body.replaceChildren(el("div", { id: "edge" }), bar, code, map, wide, list, looks, typed);
wear({});
try {
  const meta = await api.fetchJSON("items/__meta__");
  repo = meta.body.checkout.split("/").pop();
  await Promise.all([refresh(), styled]);
  if (meta.body.font) document.documentElement.style.setProperty("--code", `"${meta.body.font.replace(/["\\]/g, "")}", ui-monospace, Menlo, monospace`);
  threads = await api.fetchJSON("threads");
  sourceOf(meta.body);
  if (await toLink()) tabs.postMessage("here");
  else if (files.length) {
    const last = Math.max(0, files.findIndex((f) => f.path === saved.file));
    await go(isOut(files[last]) ? nearest(last) : last);
  } else nothing();
  addEventListener("hashchange", () => void toLink().catch((e) => console.warn(e)));
  code.focus({ preventScroll: true });
} catch (e) {
  console.error(e);
  code.replaceChildren(el("div", { className: "blank", textContent: "The diff did not load. Reload the page." }));
}
window.WebCompanion.init({ onDelta: follow });
