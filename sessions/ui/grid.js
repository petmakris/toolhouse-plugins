"use strict";
// Profiles: one grid, tools down the side and profiles across the top (1 January 2027: the old overview held six jobs
// on one screen). GET /api/profiles gives the profiles, the tools and the folders. A cell shows what the profile does
// with the tool: adds it (solid), leaves it to the login (pale), or turns it off (ring). A click moves the cell to its
// next state; changes wait for Save, which reads the profiles again and sends one POST /api/profiles/save per changed
// profile (it commits and pushes): the newest lists with this page's own cells on top, so a change saved meanwhile in
// another tab stays. A folder chip under a profile moves the folder at once (POST /api/profiles/folder).

// draft: profile name -> {tool id: state}, only the cells this page changed; every read keeps them over the newest lists.
// seq numbers the reads and writes: a read that answers after a newer read or write began is dropped.
const G = { data: null, draft: {}, busy: false, open: null, anchor: null, cells: new Map(), focus: null, seq: 0 };
const gmsg = (text, bad) => flash("p-msg", text, bad);
const G_GROUPS = [["Skills", "pluginDir"], ["Connectors", "mcp"], ["Plugins", "plugin"]];

const gCopyOf = (p) => ({ pluginDirs: p.pluginDirs.slice(), denied: p.denied.slice(), disabledPlugins: p.disabledPlugins.slice(), enabledPlugins: (p.enabledPlugins || []).slice() });
const gWithout = (list, id) => list.filter((x) => x !== id);
const gWithIt = (list, id) => (list.includes(id) ? list : list.concat([id]));

// The states a cell may take, in click order, or null when the profile cannot change it.
function gStatesOf(p, t) {
  if (t.kind === "pluginDir") return t.locked ? null : ["on", "off"];
  if (t.kind === "mcp") return p.claudeAiOff && t.id.startsWith("mcp__claude_ai_") ? null : ["base", "off"];
  // A plugin the login already has on cannot be "added": only one the login has off is turned on by the profile.
  return t.loginOff ? ["on", "off"] : ["base", "off"];
}
function gStateOf(p, d, t) {
  if (t.kind === "pluginDir") return d.pluginDirs.includes(t.id) ? "on" : "off";
  if (t.kind === "mcp") {
    if (d.denied.includes(t.id)) return "off";
    if (t.id.startsWith("mcp__claude_ai_")) return p.claudeAiOff ? "off" : "base";
    return (p.deniedServers || []).includes(t.id.slice(5)) ? "off" : "base";
  }
  if (d.enabledPlugins.includes(t.id)) return "on";
  if (d.disabledPlugins.includes(t.id)) return "off";
  return t.loginOff ? "off" : "base";
}
function gSetState(d, t, s) {
  if (t.kind === "pluginDir") d.pluginDirs = s === "on" ? gWithIt(d.pluginDirs, t.id) : gWithout(d.pluginDirs, t.id);
  else if (t.kind === "mcp") d.denied = s === "off" ? gWithIt(d.denied, t.id) : gWithout(d.denied, t.id);
  else {
    d.enabledPlugins = s === "on" ? gWithIt(d.enabledPlugins, t.id) : gWithout(d.enabledPlugins, t.id);
    d.disabledPlugins = s === "off" && !t.loginOff ? gWithIt(d.disabledPlugins, t.id) : gWithout(d.disabledPlugins, t.id);
  }
}
const gWORD = { on: "added", base: "from the login", off: "off" };

// What the profile's lists say now, and what the page shows: this page's own change when it has one.
const gSaved = (p, t) => gStateOf(p, gCopyOf(p), t);
const gShown = (p, t) => { const d = G.draft[p.name]; return d && t.id in d ? d[t.id] : gSaved(p, t); };

// Drop the cells that now match the lists (the same change saved elsewhere) and the profiles or tools that are gone.
// A tool missing from a reading whose tool list failed (toolsError) is kept: it is unknown, not gone.
function gRebase() {
  for (const name of Object.keys(G.draft)) {
    const p = G.data.profiles.find((x) => x.name === name), d = G.draft[name];
    for (const id of Object.keys(d)) {
      const t = G.data.tools.find((x) => x.id === id);
      if (p && !t && G.data.toolsError) continue;
      if (!p || !t || !(gStatesOf(p, t) || []).includes(d[id]) || d[id] === gSaved(p, t)) delete d[id];
    }
    if (!Object.keys(d).length) delete G.draft[name];
  }
}

function gChanges() {
  const out = [];
  for (const p of G.data.profiles)
    for (const id of Object.keys(G.draft[p.name] || {})) {
      const t = G.data.tools.find((x) => x.id === id);
      if (t && G.draft[p.name][id] !== gSaved(p, t)) out.push([p.name, id]);
    }
  return out;
}

// The cells whose tool the last reading does not list: kept, not saved, and said.
const gUnknown = () => Object.values(G.draft).reduce((n, d) => n + Object.keys(d).filter((id) => !G.data.tools.some((t) => t.id === id)).length, 0);

// The lists to save for one profile: its newest lists with this page's cells set on them.
function gListsOf(p) {
  const d = gCopyOf(p);
  for (const [id, s] of Object.entries(G.draft[p.name] || {})) {
    const t = G.data.tools.find((x) => x.id === id);
    if (t) gSetState(d, t, s);
  }
  return d;
}

function gCell(p, t) {
  const s = gShown(p, t), states = gStatesOf(p, t);
  const moved = s !== gSaved(p, t);
  const b = el("button", { type: "button", class: "g-dot " + s + (moved ? " moved" : ""), title: t.label + " in " + p.name + ": " + gWORD[s],
    "aria-label": t.label + " in " + p.name + ": " + gWORD[s], "data-key": p.name + "|" + t.id, disabled: !states || G.busy });
  G.cells.set(p.name + "|" + t.id, b);
  if (states) b.addEventListener("click", () => {
    const next = states[(states.indexOf(s) + 1) % states.length] || states[0];
    const d = G.draft[p.name] || (G.draft[p.name] = {});
    if (next === gSaved(p, t)) delete d[t.id]; else d[t.id] = next;
    if (!Object.keys(d).length) delete G.draft[p.name];
    G.focus = p.name + "|" + t.id;  // renderGrid builds the table again: focus goes back to this cell
    renderGrid();
  });
  return el("td", { class: "g-c" + (p.name === gJob() ? " g-job" : "") }, b);
}

// The first character as a person sees it: a whole emoji, never half of one.
function gFirst(label) {
  if (typeof Intl !== "undefined" && Intl.Segmenter) for (const g of new Intl.Segmenter().segment(label)) return g.segment;
  return Array.from(label)[0] || "";
}

function gTile(label) {
  return el("span", { class: "g-tile", style: "--h:" + hue(label), "aria-hidden": "true" }, gFirst(label).toUpperCase());
}

// The job profile's name: background jobs run with it, so its column has no + (GET /api/profiles gives it).
const gJob = () => (G.data && G.data.jobProfile) || "";

function gCloseMenu(back) {
  const anchor = G.anchor;
  G.open = null; G.anchor = null;
  document.querySelectorAll(".g-menu").forEach((m) => m.remove());
  if (anchor) anchor.setAttribute("aria-expanded", "false");
  if (back && anchor && anchor.isConnected) anchor.focus();
}
document.addEventListener("click", (e) => { if (G.open && !e.target.closest(".g-menu, .g-chip, .g-add")) gCloseMenu(); });
document.addEventListener("keydown", (e) => { if (e.key === "Escape" && G.open) gCloseMenu(true); });

function gPlace() {
  const m = G.open, r = G.anchor.getBoundingClientRect();
  m.style.top = (window.scrollY + r.bottom + 6) + "px";
  m.style.left = Math.max(window.scrollX + 8, Math.min(window.scrollX + r.left, window.scrollX + document.documentElement.clientWidth - m.offsetWidth - 8)) + "px";
}
// The grid scrolls sideways inside its card: the menu follows its chip, and closes once the chip is out of the card.
document.addEventListener("scroll", (e) => {
  if (!G.open || (e.target.closest && e.target.closest(".g-menu"))) return;
  const card = G.anchor.closest(".g-card"), r = G.anchor.getBoundingClientRect(), c = card ? card.getBoundingClientRect() : null;
  if (!G.anchor.isConnected || (c && (r.right < c.left || r.left > c.right))) gCloseMenu(); else gPlace();
}, true);

function gMenu(anchor, items) {
  gCloseMenu();
  const m = el("div", { class: "g-menu", role: "menu" }, items);
  m.addEventListener("keydown", (e) => {  // the arrow keys move between the items; Tab leaves the menu
    const live = [...m.querySelectorAll("button:not(:disabled)")], i = live.indexOf(document.activeElement);
    const to = { ArrowDown: live[(i + 1) % live.length], ArrowUp: live[(i - 1 + live.length) % live.length], Home: live[0], End: live[live.length - 1] }[e.key];
    if (to) { e.preventDefault(); to.focus(); } else if (e.key === "Tab") gCloseMenu(true);
  });
  document.body.append(m);
  anchor.setAttribute("aria-haspopup", "menu");
  anchor.setAttribute("aria-expanded", "true");
  G.anchor = anchor;
  G.open = m;
  gPlace();
  const first = m.querySelector("button:not(:disabled)");
  if (first) first.focus();
}

// After the grid is drawn again, the focus goes to the folder's chip where it is now, else to the + it came from.
async function gMoveFolder(path, profile) {
  const from = G.anchor && G.anchor.classList.contains("g-add") ? G.anchor.getAttribute("aria-label") : null;
  gCloseMenu();
  if (G.busy) return;
  G.busy = true; G.seq++; renderGrid();
  gmsg("Moving " + tilde(path) + "…");
  let failed = null;
  try {
    await post("/api/profiles/folder", { folder: path, profile: profile || null });
    gmsg(tilde(path) + (profile ? " → " + profile : " has no profile now"));
  } catch (e) { failed = tilde(path) + " was not moved: " + e.message; gmsg(failed, true); }
  G.busy = false;
  await loadGrid(false, failed);
  const at = [...document.querySelectorAll(".g-chip[data-path]")].find((c) => c.dataset.path === path)
    || [...document.querySelectorAll(".g-add")].find((b) => b.getAttribute("aria-label") === from)
    || document.querySelector(".g-top button");
  if (at) at.focus();
}

function gFolderMenu(anchor, f) {
  const here = f.source.profile;
  gMenu(anchor, G.data.profiles.filter((p) => p.name !== gJob() || p.name === here).map((p) =>
    el("button", { type: "button", role: "menuitem", class: "g-mi" + (p.name === here ? " cur" : ""), disabled: p.name === here,
      onclick: () => gMoveFolder(f.path, p.name) }, chip(p.name))).concat([
    el("button", { type: "button", role: "menuitem", class: "g-mi g-none", onclick: () => gMoveFolder(f.path, null) }, "none")]));
}

function gAddMenu(anchor, name) {
  const free = G.data.folders.filter((f) => f.source.kind === "none").sort((a, b) => b.sessions - a.sessions);
  gMenu(anchor, free.length ? free.map((f) => el("button", { type: "button", role: "menuitem", class: "g-mi mono", onclick: () => gMoveFolder(f.path, name) },
    el("span", {}, tilde(f.path)), el("span", { class: "g-n" }, String(f.sessions))))
    : [el("div", { class: "g-mi dim" }, "—")]);
}

// A long path keeps its end, where folders differ: "…" and the last 23 characters.
const gShort = (p) => { const t = tilde(p).replace(/^~\/projects\//, ""); return t.length > 24 ? "…" + t.slice(-23) : t; };

// Folders a chip cannot move: a hand-written .claude-launch, or one inherited from a folder above.
function gFixed() {
  const fixed = G.data.folders.filter((f) => f.source.kind === "custom" || f.source.kind === "inherited");
  if (!fixed.length) return null;
  return el("div", { class: "g-fixed" }, el("span", { class: "g-fixed-h" }, "Set by hand"),
    fixed.map((f) => el("span", { class: "g-chip ghost", title: tilde(f.path) + (f.source.kind === "inherited" ? " uses the .claude-launch of " + f.source.from : " has a hand-written .claude-launch, never rewritten") },
      gShort(f.path), f.source.kind === "inherited" && f.source.profile ? el("span", { class: "g-n" }, f.source.profile) : null)));
}

function gHead(p) {
  const kids = [];
  const job = p.name === gJob();
  if (job) kids.push(el("span", { class: "g-chip ghost", title: "background jobs" }, sicon("terminal"), " jobs"));
  for (const f of G.data.folders.filter((x) => x.source.kind === "here" && x.source.profile === p.name))
    kids.push(el("button", { type: "button", class: "g-chip", title: tilde(f.path), "aria-haspopup": "menu", "data-path": f.path, disabled: G.busy, onclick: (e) => gFolderMenu(e.currentTarget, f) }, gShort(f.path)));
  if (!job) kids.push(el("button", { type: "button", class: "g-add", "aria-label": "Add a folder to " + p.name, title: "Add a folder", "aria-haspopup": "menu", disabled: G.busy, onclick: (e) => gAddMenu(e.currentTarget, p.name) }, "+"));
  return el("th", { class: "g-ph" + (job ? " g-job" : ""), scope: "col" }, chip(p.name, "g-pill"), el("div", { class: "g-chips" }, kids));
}

function renderGrid() {
  const box = $("g-main");
  if (!G.data) return;
  // A redraw keeps the sideways scroll and the focused control; an open menu whose chip is redrawn closes.
  const keyOf = (b) => b.getAttribute("data-key") || b.getAttribute("data-path") || b.getAttribute("aria-label") || b.title || b.textContent;
  const oldCard = box.querySelector(".g-card"), left = oldCard ? oldCard.scrollLeft : 0;
  const had = document.activeElement && box.contains(document.activeElement) ? keyOf(document.activeElement) : null;
  if (G.open && box.contains(G.anchor)) gCloseMenu();
  G.cells.clear();
  const profs = G.data.profiles.slice().sort((a, b) => (a.name === gJob()) - (b.name === gJob()) || a.name.localeCompare(b.name));
  const rows = [];
  for (const [label, kind] of G_GROUPS) {
    const tools = G.data.tools.filter((t) => t.kind === kind);
    if (!tools.length) continue;
    rows.push(el("tr", { class: "g-grp" }, el("th", { colspan: String(profs.length + 1), scope: "colgroup" }, label)));
    for (const t of tools)
      rows.push(el("tr", {}, el("th", { class: "g-tool", scope: "row", title: t.label }, gTile(t.label), el("span", { class: "g-name" }, t.label)), profs.map((p) => gCell(p, t))));
  }
  const none = G.data.folders.filter((f) => f.source.kind === "none").length;
  const n = gChanges().length;
  box.replaceChildren(...[
    el("div", { class: "g-top" }, el("h2", {}, "Profiles"),
      none ? el("span", { class: "g-loose", title: "folders whose sessions get everything the login has" }, none + (none === 1 ? " folder with none" : " folders with none")) : null,
      el("span", { class: "grow" }),
      el("button", { type: "button", class: "act ic-btn", title: "Read again", "aria-label": "Read again", disabled: G.busy, onclick: () => loadGrid(true) }, sicon("rotate-ccw"))),
    gFixed(),
    el("div", { class: "card g-card" }, el("table", { class: "g-table" },
      el("thead", {}, el("tr", {}, el("th", { class: "g-corner" }), profs.map(gHead))),
      el("tbody", {}, rows))),
    n ? el("div", { class: "g-save", role: "region", "aria-label": "Unsaved changes" },
      el("button", { type: "button", class: "act", disabled: G.busy, onclick: () => { G.draft = {}; renderGrid(); } }, "Undo"),
      el("button", { type: "button", class: "act primary", disabled: G.busy, onclick: saveGrid }, "Save " + n + (n === 1 ? " change" : " changes"))) : null].filter(Boolean));
  const card = box.querySelector(".g-card");
  if (card) card.scrollLeft = left;
  const again = G.focus ? G.cells.get(G.focus) : had ? [...box.querySelectorAll("button")].find((b) => keyOf(b) === had) : null;
  G.focus = null;
  if (again && !again.disabled) again.focus();
}

async function saveGrid() {
  if (G.busy) return;
  G.busy = true; renderGrid();
  const done = [], failed = [], unpushed = [];
  const seq = ++G.seq;
  try {
    // Another tab or computer may have saved since this page read: save on top of the newest lists.
    const fresh = await getJSON("/api/profiles");
    if (seq === G.seq) gTake(fresh);
  } catch (e) {
    G.busy = false; renderGrid();
    gmsg("Not saved: " + e.message, true);
    return;
  }
  const names = [...new Set(gChanges().map((c) => c[0]))];
  for (const name of names) {
    const d = gListsOf(G.data.profiles.find((p) => p.name === name)), tools = G.data.tools;
    const dirs = tools.filter((t) => t.kind === "pluginDir" && d.pluginDirs.includes(t.id)).map((t) => t.id)
      .concat(d.pluginDirs.filter((x) => !tools.some((t) => t.id === x)));
    try {
      const r = await post("/api/profiles/save", { name, denied: d.denied, disabledPlugins: d.disabledPlugins, enabledPlugins: d.enabledPlugins, pluginDirs: dirs });
      delete G.draft[name];
      done.push(name);
      if (r.committed && !r.pushed && r.hasRemote !== false) unpushed.push(name + ": " + (r.pushError || "not pushed"));
    } catch (e) { failed.push(name + ": " + e.message); }  // the other profiles of this Save still go
  }
  G.busy = false;
  await loadGrid();
  const said = [];
  if (done.length) said.push("Saved " + done.join(", ") + (unpushed.length ? ", but the push failed. " + unpushed.join("; ") : ""));
  if (failed.length) said.push("Not saved, " + failed.join("; "));
  const unknown = G.data ? gUnknown() : 0;
  if (unknown) said.push(unknown + (unknown === 1 ? " change" : " changes") + " not saved: the tools could not be read (" + G.data.toolsError + ")");
  if (!names.length && !unknown) said.push("Nothing to save: the profiles already say this");
  gmsg(said.join(". "), failed.length > 0 || unpushed.length > 0 || unknown > 0);
}

// A new reading: this page's own changes stay over it.
function gTake(data) {
  G.data = data;
  if (G.data.home) H.home = G.data.home;
  gRebase();
}

// keep: a message that must stay (a write that failed); a read that fails then does not replace it.
async function loadGrid(refresh, keep) {
  const seq = ++G.seq;
  try {
    const data = await getJSON("/api/profiles" + (refresh ? "?refresh=1" : ""));
    if (seq !== G.seq) return;  // a newer read or a write began meanwhile
    gTake(data);
    if (!keep && G.data.notConfigured) gmsg(G.data.notConfigured, true);
    else if (!keep && G.data.toolsError) gmsg(G.data.toolsError, true);
    renderGrid();
  } catch (e) {
    if (seq !== G.seq) return;
    if (!keep) gmsg("Cannot read the profiles: " + e.message, true);
    renderGrid();
  }
}

// Coming back to the page reads the grid again, as the Sessions list does: a change saved in another tab shows, and
// this page's own unsaved cells stay on top.
function gReadOnReturn() { if (G.data && !G.busy && !$("view-profiles").hidden) loadGrid(); }
window.addEventListener("focus", gReadOnReturn);
document.addEventListener("visibilitychange", () => { if (document.visibilityState === "visible") gReadOnReturn(); });
