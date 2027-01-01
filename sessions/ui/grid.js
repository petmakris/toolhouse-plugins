"use strict";
// Profiles: one grid, tools down the side and profiles across the top (1 January 2027: the old overview held six jobs
// on one screen). GET /api/profiles gives the profiles, the tools and the folders. A cell shows what the profile does
// with the tool: adds it (solid), leaves it to the login (pale), or turns it off (ring). A click moves the cell to its
// next state; changes wait for Save, which sends one POST /api/profiles/save per changed profile (it commits and
// pushes). A folder chip under a profile moves the folder at once (POST /api/profiles/folder).

const G = { data: null, draft: {}, busy: false, open: null };
const gmsg = (text, bad) => flash("p-msg", text, bad);
const G_GROUPS = [["Skills", "pluginDir"], ["Connectors", "mcp"], ["Plugins", "plugin"]];

const gCopyOf = (p) => ({ pluginDirs: p.pluginDirs.slice(), denied: p.denied.slice(), disabledPlugins: p.disabledPlugins.slice(), enabledPlugins: (p.enabledPlugins || []).slice() });
const gWithout = (list, id) => list.filter((x) => x !== id);
const gWithIt = (list, id) => (list.includes(id) ? list : list.concat([id]));
const gDraftOf = (name) => G.draft[name] || gCopyOf(G.data.profiles.find((p) => p.name === name));

// The states a cell may take, in click order, or null when the profile cannot change it.
function gStatesOf(p, t) {
  if (t.kind === "pluginDir") return t.locked ? null : ["on", "off"];
  if (t.kind === "mcp") return p.claudeAiOff && t.id.startsWith("mcp__claude_ai_") ? null : ["base", "off"];
  return t.loginOff ? ["on", "off"] : ["base", "on", "off"];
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

function gChanges() {
  const out = [];
  for (const p of G.data.profiles) {
    const d = G.draft[p.name];
    if (!d) continue;
    for (const t of G.data.tools) if (gStateOf(p, d, t) !== gStateOf(p, gCopyOf(p), t)) out.push([p.name, t.id]);
  }
  return out;
}

function gCell(p, t) {
  const d = gDraftOf(p.name), s = gStateOf(p, d, t), states = gStatesOf(p, t);
  const moved = G.draft[p.name] && s !== gStateOf(p, gCopyOf(p), t);
  const b = el("button", { type: "button", class: "g-dot " + s + (moved ? " moved" : ""), title: t.label + " in " + p.name + ": " + gWORD[s],
    "aria-label": t.label + " in " + p.name + ": " + gWORD[s], disabled: !states || G.busy });
  if (states) b.addEventListener("click", () => {
    const next = states[(states.indexOf(s) + 1) % states.length] || states[0];
    const nd = gDraftOf(p.name);
    gSetState(nd, t, next);
    G.draft[p.name] = nd;
    renderGrid();
  });
  return el("td", { class: "g-c" + (p.name === "job" ? " g-job" : "") }, b);
}

function gTile(label) {
  return el("span", { class: "g-tile", style: "--h:" + hue(label), "aria-hidden": "true" }, label.slice(0, 1).toUpperCase());
}

function gCloseMenu() { G.open = null; document.querySelectorAll(".g-menu").forEach((m) => m.remove()); }
document.addEventListener("click", (e) => { if (G.open && !e.target.closest(".g-menu, .g-chip, .g-add")) gCloseMenu(); });
document.addEventListener("keydown", (e) => { if (e.key === "Escape") gCloseMenu(); });

function gMenu(anchor, items) {
  gCloseMenu();
  const m = el("div", { class: "g-menu", role: "menu" }, items);
  document.body.append(m);
  const r = anchor.getBoundingClientRect();
  m.style.top = (window.scrollY + r.bottom + 6) + "px";
  m.style.left = Math.max(8, Math.min(window.scrollX + r.left, window.scrollX + document.documentElement.clientWidth - m.offsetWidth - 8)) + "px";
  G.open = m;
  const first = m.querySelector("button");
  if (first) first.focus();
}

async function gMoveFolder(path, profile) {
  gCloseMenu();
  G.busy = true;
  try {
    await post("/api/profiles/folder", { folder: path, profile: profile || null });
    gmsg(tilde(path) + (profile ? " → " + profile : " has no profile now"));
  } catch (e) { gmsg(e.message, true); }
  G.busy = false;
  await loadGrid();
}

function gFolderMenu(anchor, f) {
  const here = f.source.profile;
  gMenu(anchor, G.data.profiles.filter((p) => p.name !== "job").map((p) =>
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

const gShort = (p) => tilde(p).replace(/^~\/projects\//, "");

function gHead(p) {
  const kids = [];
  if (p.name === "job") kids.push(el("span", { class: "g-chip ghost", title: "background jobs" }, sicon("terminal"), " jobs"));
  else {
    for (const f of G.data.folders.filter((x) => x.source.kind === "here" && x.source.profile === p.name))
      kids.push(el("button", { type: "button", class: "g-chip", title: tilde(f.path), onclick: (e) => gFolderMenu(e.currentTarget, f) }, gShort(f.path)));
    kids.push(el("button", { type: "button", class: "g-add", "aria-label": "Add a folder to " + p.name, title: "Add a folder", onclick: (e) => gAddMenu(e.currentTarget, p.name) }, "+"));
  }
  return el("th", { class: "g-ph" + (p.name === "job" ? " g-job" : ""), scope: "col" }, chip(p.name, "g-pill"), el("div", { class: "g-chips" }, kids));
}

function renderGrid() {
  const box = $("g-main");
  if (!G.data) return;
  const profs = G.data.profiles.slice().sort((a, b) => (a.name === "job") - (b.name === "job") || a.name.localeCompare(b.name));
  const rows = [];
  for (const [label, kind] of G_GROUPS) {
    const tools = G.data.tools.filter((t) => t.kind === kind);
    if (!tools.length) continue;
    rows.push(el("tr", { class: "g-grp" }, el("th", { colspan: String(profs.length + 1), scope: "colgroup" }, label)));
    for (const t of tools)
      rows.push(el("tr", {}, el("th", { class: "g-tool", scope: "row" }, gTile(t.label), el("span", {}, t.label)), profs.map((p) => gCell(p, t))));
  }
  const none = G.data.folders.filter((f) => f.source.kind === "none").length;
  const n = gChanges().length;
  box.replaceChildren(...[
    el("div", { class: "g-top" }, el("h2", {}, "Profiles"),
      none ? el("span", { class: "g-loose", title: "folders whose sessions get everything the login has" }, none + " folders with none") : null,
      el("span", { class: "grow" }),
      el("button", { type: "button", class: "act ic-btn", title: "Read again", "aria-label": "Read again", onclick: () => loadGrid(true) }, sicon("rotate-ccw"))),
    el("div", { class: "card g-card" }, el("table", { class: "g-table" },
      el("thead", {}, el("tr", {}, el("th", { class: "g-corner" }), profs.map(gHead))),
      el("tbody", {}, rows))),
    n ? el("div", { class: "g-save", role: "region", "aria-label": "Unsaved changes" },
      el("button", { type: "button", class: "act", disabled: G.busy, onclick: () => { G.draft = {}; renderGrid(); } }, "Undo"),
      el("button", { type: "button", class: "act primary", disabled: G.busy, onclick: saveGrid }, "Save " + n + (n === 1 ? " change" : " changes"))) : null].filter(Boolean));
}

async function saveGrid() {
  if (G.busy) return;
  G.busy = true; renderGrid();
  const names = [...new Set(gChanges().map((c) => c[0]))];
  const done = [];
  try {
    for (const name of names) {
      const d = G.draft[name], tools = G.data.tools;
      const dirs = tools.filter((t) => t.kind === "pluginDir" && d.pluginDirs.includes(t.id)).map((t) => t.id)
        .concat(d.pluginDirs.filter((x) => !tools.some((t) => t.id === x)));
      await post("/api/profiles/save", { name, denied: d.denied, disabledPlugins: d.disabledPlugins, enabledPlugins: d.enabledPlugins, pluginDirs: dirs });
      delete G.draft[name];
      done.push(name);
    }
    gmsg("Saved " + done.join(", "));
  } catch (e) { gmsg(e.message, true); }
  G.busy = false;
  await loadGrid();
}

async function loadGrid(refresh) {
  try {
    G.data = await getJSON("/api/profiles" + (refresh ? "?refresh=1" : ""));
    if (G.data.home) H.home = G.data.home;
    if (G.data.toolsError) gmsg(G.data.toolsError, true);
    renderGrid();
  } catch (e) { gmsg("Cannot read the profiles: " + e.message, true); }
}
