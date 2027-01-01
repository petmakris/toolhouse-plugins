"use strict";
// Compare logins (GET /api/accounts, sessions_accounts.py and sessions_cleanup.py), its own tab: only the grid and its
// filters (19 December 2026: one purpose per screen, no helper text). One column per Claude login of this computer, one
// row per plugin, MCP server and skill; each cell is an icon whose word is its tooltip. A "needs sign-in", "failed" or
// "hidden" cell is a button with what can be done about it, and every change waits in a bar until Save
// (POST /api/accounts/save). It reads when its view first opens, on Read again and after a Save; nothing polls. Loaded after kit.js and skills.js, so el(), $(), getJSON(),
// post() and flash() are there. Every value reaches the page through textContent, never as markup. The tab sat inside
// Skills until 0.8.2; a tester could not find it there.

(() => {
const AC = { note: "", noteBad: false, data: null, loading: false, again: false, filter: null, group: "mcp", staged: new Map(), busy: false, open: new Set(), ticks: new Map(), details: false, barOpen: null };
const VIEW = () => $("view-logins");
const narrow = () => matchMedia("(max-width: 700px)").matches;
const GROUPS = [["plugin", "Plugins"], ["mcp", "MCP servers"], ["skill", "Skills"]];
// what each word means, in plain words: each cell's tooltip
const MEANS = { "connected": "works in this login", "needs sign-in": "listed, but nobody signed in, so it gives no tools",
  "failed": "listed, but it does not answer", "absent": "this login does not have it", "hidden": "a profile hides it from its sessions",
  "denied": "this login's settings switch it off", "on": "switched on", "off": "installed but switched off", "not installed": "this login does not have it",
  "unknown": "not read: the command for this login failed. Press Read again" };
// word -> tone: ok (has it), mid (has it, but limited), warn (listed but not working), off (lacks it)
const TONE = { "on": "ok", "connected": "ok", "every session": "ok", "name only": "mid", "typed only": "mid",
  "needs sign-in": "warn", "failed": "warn", "warning": "warn", "unknown": "warn",
  "off": "off", "denied": "off", "absent": "off", "not installed": "off" };
const BAD = (w) => w === "needs sign-in" || w === "failed";
// word -> icon (Lucide 0.460.0, ISC license, path data copied unchanged): the cell shows the icon, the word is its tooltip
Object.assign(ICONS, {
  "circle-check": [["circle", { cx: "12", cy: "12", r: "10" }], ["path", { d: "m9 12 2 2 4-4" }]],
  "circle-x": [["circle", { cx: "12", cy: "12", r: "10" }], ["path", { d: "m15 9-6 6" }], ["path", { d: "m9 9 6 6" }]],
  "circle-help": [["circle", { cx: "12", cy: "12", r: "10" }], ["path", { d: "M9.09 9a3 3 0 0 1 5.83 1c0 2-3 3-3 3" }], ["path", { d: "M12 17h.01" }]],
  "log-in": [["path", { d: "M15 3h4a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-4" }], ["polyline", { points: "10 17 15 12 10 7" }], ["line", { x1: "15", x2: "3", y1: "12", y2: "12" }]],
  "ban": [["circle", { cx: "12", cy: "12", r: "10" }], ["path", { d: "m4.9 4.9 14.2 14.2" }]],
  "minus": [["path", { d: "M5 12h14" }]],
  "eye-off": [["path", { d: "M10.733 5.076a10.744 10.744 0 0 1 11.205 6.575 1 1 0 0 1 0 .696 10.747 10.747 0 0 1-1.444 2.49" }], ["path", { d: "M14.084 14.158a3 3 0 0 1-4.242-4.242" }], ["path", { d: "M17.479 17.499a10.75 10.75 0 0 1-15.417-5.151 1 1 0 0 1 0-.696 10.75 10.75 0 0 1 4.446-5.143" }], ["path", { d: "m2 2 20 20" }]],
  "refresh-cw": [["path", { d: "M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8" }], ["path", { d: "M21 3v5h-5" }], ["path", { d: "M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16" }], ["path", { d: "M8 16H3v5" }]],
});
const GLYPH = { "on": "circle-check", "connected": "circle-check", "every session": "circle-check", "name only": "circle-dot", "typed only": "circle-dot",
  "needs sign-in": "log-in", "failed": "circle-x", "warning": "circle-help", "unknown": "circle-help",
  "off": "ban", "denied": "ban", "absent": "minus", "not installed": "minus", "hidden": "eye-off" };
const said = (w) => w + (MEANS[w] ? ": " + MEANS[w] : "");

// ---- facts about a cell

const D = () => AC.data || {};
const cmdOf = (login) => (D().commands || {})[login] || login;
const profiles = () => D().profiles || [];
const prefOf = (login) => profiles().filter((p) => p.login === login);
const entryOf = (login, server) => ((D().entries || {})[login] || {})[server];
const isConnector = (server) => server.startsWith("claude.ai ");
const sugg = () => D().suggestions || [];
const signFor = (server, login) => sugg().find((s) => s.kind === "sign-in" && s.server === server && s.login === login);
const removeFor = (server, login) => sugg().find((s) => s.kind === "remove-many" && s.server === server && s.logins.includes(login));
const keepOf = (profile, server) => { const k = (D().keep || {})[profile]; return k && k.names.includes(server) ? (k.why || "it is on the keep list") : ""; };
const hiddenIn = (server) => profiles().filter((p) => p.hidden.includes(server)).map((p) => p.name);
// the profiles a login's cells answer for: those whose preferred start command uses the login; for a login that no
// profile prefers, those that name no login (no start command picks one, so their sessions can run under any login)
const reaches = (login) => { const pref = prefOf(login); return pref.length ? pref : profiles().filter((p) => !p.login); };
// hidden for a login: hidden in a profile that reaches that login
const hiddenFor = (server, login) => reaches(login).filter((p) => p.hidden.includes(server)).map((p) => p.name);
const key = (c) => c.kind === "remove" ? "remove|" + c.login + "|" + c.server : c.kind + "|" + c.profile + "|" + c.server;
const staged = (c) => AC.staged.has(key(c));

function unstage(...cs) { for (const c of cs) AC.staged.delete(key(c)); render(); }

function stage(...cs) {
  for (const c of cs) {
    const opposite = c.kind === "hide" ? { ...c, kind: "show" } : c.kind === "show" ? { ...c, kind: "hide" } : null;
    if (opposite && AC.staged.has(key(opposite))) AC.staged.delete(key(opposite)); else AC.staged.set(key(c), c);
  }
  render();
}

// ---- what a label can do

function actions(r, login) {
  const w = r.cells[login], s = r.label, out = [], ent = entryOf(login, s), pref = prefOf(login);
  if (ent && ent.local) out.push({ info: true, t: "Runs on this computer: answers only while its app runs" });
  const sign = signFor(s, login);
  if (w === "needs sign-in") {
    const kept = pref.map((p) => keepOf(p.name, s)).find(Boolean);
    out.push({ kind: "how", t: "Sign in…", l: isConnector(s) ? "Shows how to connect it on claude.ai. Sessions cannot sign in for you." : "Shows how to sign in with /mcp. Sessions cannot sign in for you.",
      rec: sign ? sign.why : kept ? kept.charAt(0).toUpperCase() + kept.slice(1) + "." : "" });
  }
  const ordered = pref.concat(profiles().filter((p) => !pref.includes(p)));
  for (const p of ordered) {
    if (p.hidden.includes(s)) continue;
    const rec = pref.includes(p) && w === "needs sign-in" && !sign && !keepOf(p.name, s) && !(ent && ent.local)
      ? "Nobody signed in to it, so it gives no tools in sessions of profile " + p.name + "." : "";
    const on = staged({ kind: "hide", profile: p.name, server: s });
    out.push({ kind: "hide", profile: p.name, t: "Hide in profile " + p.name, l: "Sessions in profile " + p.name + " stop listing it. The login keeps it.", rec: on ? "" : rec, checked: on });
  }
  if (ent) {
    const rm = removeFor(s, login);
    out.push({ kind: "remove", t: "Remove from this login", l: "Deletes the entry from " + login + ", so every folder loses it. Sessions keeps a copy for Add back.",
      rec: rm && !ent.local ? rm.why.split(". ")[0] + "." : "" });
  }
  return out.sort((a, b) => (b.info ? 2 : b.rec ? 1 : 0) - (a.info ? 2 : a.rec ? 1 : 0));
}

function howSteps(server, login) {
  const cmd = cmdOf(login), start = cmd.startsWith("@") ? cmd : "CLAUDE_CONFIG_DIR=" + login + " claude";
  if (isConnector(server)) return ["Open claude.ai in a browser signed in to the account of " + cmd + ".",
    "Go to Settings, then Connectors, and connect " + server.slice("claude.ai ".length) + ".", "Come back here and refresh."];
  return ["Start Claude with " + start + ".", "Type /mcp, pick " + server + " and press Enter.",
    "Your browser opens the sign-in. When it says done, refresh here."];
}

// ---- the menu on a label

function closeMenu() { const m = $("ac-menu"); if (m) m.remove(); }
document.addEventListener("mousedown", (e) => { if (!e.target.closest("#ac-menu") && !e.target.closest(".ac-btn")) closeMenu(); });

function placeMenu(m, btn) {
  m.acBtn = btn;
  const rc = btn.getBoundingClientRect(), mw = m.offsetWidth, mh = m.offsetHeight;
  m.style.left = Math.max(8, Math.min(rc.left, innerWidth - mw - 8)) + "px";
  m.style.top = (rc.bottom + mh + 8 < innerHeight ? rc.bottom + 4 : Math.max(8, rc.top - mh - 4)) + "px";
}
// The menu is fixed on the screen: when the page or a grid scrolls it moves with its button, and it closes once the
// button has left the screen.
function followButton(e) {
  const m = $("ac-menu");
  if (!m || !m.acBtn || (e && e.target.closest && e.target.closest("#ac-menu"))) return;
  const rc = m.acBtn.getBoundingClientRect();
  if (!m.acBtn.isConnected || rc.bottom < 0 || rc.top > innerHeight || rc.right < 0 || rc.left > innerWidth) closeMenu();
  else placeMenu(m, m.acBtn);
}
document.addEventListener("scroll", followButton, true);
addEventListener("resize", () => followButton());

function menuKeys(m, btn) {
  m.addEventListener("keydown", (e) => {
    const bs = [...m.querySelectorAll("button")], i = bs.indexOf(document.activeElement);
    if (e.key === "Escape") { e.preventDefault(); closeMenu(); btn.focus(); }
    else if (e.key === "ArrowDown") { e.preventDefault(); bs[(i + 1) % bs.length].focus(); }
    else if (e.key === "ArrowUp") { e.preventDefault(); bs[(i - 1 + bs.length) % bs.length].focus(); }
    else if (e.key === "Tab") closeMenu();
  });
}

function openMenu(btn, head, items) {
  closeMenu();
  const m = el("div", { class: "ac-menu", id: "ac-menu", role: "menu", "aria-label": head }, el("div", { class: "ac-menu-h" }, head), ...items);
  document.body.append(m);
  placeMenu(m, btn);
  menuKeys(m, btn);
  const first = m.querySelector("button"); if (first) first.focus();
}

function item(a, onPick) {
  const kids = [el("b", {}, a.t, a.rec ? el("span", { class: "ac-rec", title: a.rec }, "Recommended") : null)];
  if (a.info) return el("div", { class: "ac-mi ac-info" }, ...kids);
  if (a.checked !== undefined)  // a change that can be staged or taken back: checked while it is staged
    return el("button", { type: "button", class: "ac-mi", role: "menuitemcheckbox", "aria-checked": String(a.checked), title: a.checked ? "Staged: press to take it back" : null, click: () => onPick(a) }, ...kids);
  return el("button", { type: "button", class: "ac-mi", role: "menuitem", click: () => onPick(a) }, ...kids);
}

function cellMenu(btn, r, login) {
  const head = r.label + " · " + cmdOf(login);
  openMenu(btn, head, actions(r, login).map((a) => item(a, (x) => {
    if (x.kind === "how") return showHow(btn, r.label, login);
    closeMenu();
    if (x.kind === "hide" && x.checked) unstage({ kind: "hide", profile: x.profile, server: r.label });
    else if (x.kind === "hide") stage({ kind: "hide", profile: x.profile, server: r.label });
    else if (x.kind === "remove") stage({ kind: "remove", login, server: r.label });
  })));
}

function showHow(btn, server, login) {
  closeMenu();
  const close = el("button", { type: "button", class: "act", click: () => { closeMenu(); btn.focus(); } }, "Close");
  const m = el("div", { class: "ac-menu", id: "ac-menu", role: "dialog", "aria-label": "How to sign in to " + server },
    el("div", { class: "ac-menu-h" }, "Sign in to " + server + " for " + cmdOf(login)),
    el("ol", { class: "ac-how" }, ...howSteps(server, login).map((t) => el("li", {}, t))), el("div", { class: "ac-menu-btns" }, close));
  document.body.append(m);
  placeMenu(m, btn);
  menuKeys(m, btn);
  close.focus();
}

function hiddenMenu(btn, r, profile) {
  openMenu(btn, r.label + " · hidden in profile " + profile, [item(
    { kind: "show", t: "Show again", l: "Sessions in profile " + profile + " list it again." },
    () => { closeMenu(); stage({ kind: "show", profile, server: r.label }); })]);
}

// ---- cells

const glyph = (word) => { const i = icon(GLYPH[word] || "circle-help"); i.setAttribute("aria-hidden", "true"); return i; };
const tag = (word) => el("span", { class: "ac-ic ac-" + (TONE[word] || "mid"), title: said(word), role: "img", "aria-label": word }, glyph(word));
// a staged cell: pressing it again takes the change back
function stagedTag(word, c, was) {
  const b = el("button", { type: "button", class: "ac-staged ac-unstage", title: "Press to take this change back", "aria-label": word + ": press to take this change back" }, word);
  b.addEventListener("click", () => unstage(c));
  b.title = word + " (was " + was + "). Press to take it back";
  return el("td", { class: "ac-cell" }, b);
}

function mcpCell(r, login) {
  const w = r.cells[login] || "unknown", s = r.label;
  const pend = [...AC.staged.values()].find((c) => c.server === s && ((c.kind === "remove" && c.login === login) || (c.kind === "hide" && w !== "absent" && reaches(login).some((p) => p.name === c.profile))));
  if (pend) return stagedTag(pend.kind === "hide" ? "will hide" : "will remove", pend, w);
  const hid = hiddenFor(s, login);
  if (hid.length && w !== "absent") {
    const showing = AC.staged.has(key({ kind: "show", profile: hid[0], server: s }));
    if (showing) return stagedTag("will show again", { kind: "show", profile: hid[0], server: s }, "hidden in " + hid[0]);
    const b = el("button", { type: "button", class: "ac-ic ac-off ac-btn", title: "hidden in profile " + hid[0] + " (" + w + ")", "aria-haspopup": "menu", "aria-label": "hidden in profile " + hid[0] + ": " + s + " for " + login + ". Open actions" }, glyph("hidden"));
    b.addEventListener("click", () => hiddenMenu(b, r, hid[0]));
    return el("td", { class: "ac-cell" }, b);
  }
  if (!BAD(w)) return el("td", { class: "ac-cell" }, tag(w));
  const b = el("button", { type: "button", class: "ac-ic ac-" + (TONE[w] || "mid") + " ac-btn", title: said(w), "aria-haspopup": "menu", "aria-label": w + ": " + s + " for " + login + ". Open actions" }, glyph(w));
  b.addEventListener("click", () => cellMenu(b, r, login));
  return el("td", { class: "ac-cell" }, b);
}

const cell = (word) => el("td", { class: "ac-cell" }, tag(word));

// ---- rows and filters

const logins = () => (D().accounts || []).map((a) => a.name);
const needsAttention = (r) => r.group === "mcp" && logins().some((l) => BAD(r.cells[l]) && !hiddenFor(r.label, l).length);
const isHidden = (r) => r.group === "mcp" && hiddenIn(r.label).length > 0;

function filterButtons() {
  const rows = D().rows || [], att = rows.filter(needsAttention).length, hid = rows.filter(isHidden).length;
  const opts = [["attention", "Needs attention", att]];
  if (hid) opts.push(["hidden", "Hidden", hid]);
  opts.push(["diff", "Differences"], ["all", "All"]);
  if (AC.filter === "hidden" && !hid) AC.filter = "diff";
  $("ac-only").replaceChildren(...opts.map(([v, label, n]) => el("button", { type: "button", "aria-pressed": String(AC.filter === v),
    click: () => { AC.filter = v; render(); } }, label, n === undefined ? null : el("span", { class: "ac-n" }, String(n)))));
}

function table(g, label, rows, accts) {
  const head = el("tr", {}, el("th", { class: "ac-name", scope: "col" }),
    ...accts.map((a) => {
      const about = (D().about || {})[a.name], p = prefOf(a.name).map((x) => "profile " + x.name).join(", ");
      const tip = [a.name, a.bad ? "Could not be read: " + a.bad + ". Press Read again." : "", about, p, a.shared.length ? "same plugin switches as " + a.shared.map(cmdOf).join(", ") : ""].filter(Boolean).join("\n");
      return el("th", { scope: "col", title: tip }, el("div", { class: "ac-acct" }, cmdOf(a.name)));
    }));
  return el("table", { class: "ac-table", "aria-label": label, style: "min-width:" + (160 + 170 * accts.length) + "px" }, el("thead", {}, head),
    el("tbody", {}, ...rows.map((r) => {
      const hid = g === "mcp" ? hiddenIn(r.label) : [];
      return el("tr", { class: r.differs && AC.filter === "all" ? "ac-diff" : "", "data-row": r.label },
        el("th", { class: "ac-name", scope: "row", title: [r.label, r.sub, hid.length ? "hidden in profile " + hid.join(", ") : ""].filter(Boolean).join("\n") }, el("div", { class: "ac-t" }, r.label)),
        ...accts.map((a) => g === "mcp" ? mcpCell(r, a.name) : cell(r.cells[a.name] || "unknown")));
    })));
}

function render() {
  const d = AC.data, body = $("ac-body");
  if (!d) return;
  if (!AC.filter) AC.filter = "diff";
  filterButtons();
  groupButtons();
  $("ac-notes").replaceChildren(...(AC.note ? [el("p", { class: "ac-none" + (AC.noteBad ? " bad" : "") }, AC.note)] : []));
  const accts = d.accounts || [], blocks = [];
  const only = AC.filter === "attention" || AC.filter === "hidden";
  for (const [g, label] of GROUPS) {
    if (g !== (only ? "mcp" : AC.group)) continue;
    const all = (d.rows || []).filter((r) => r.group === g);
    const rows = AC.filter === "attention" ? all.filter(needsAttention) : AC.filter === "hidden" ? all.filter(isHidden)
      : AC.filter === "diff" ? all.filter((r) => r.differs) : all;
    const none = el("div", { class: "ac-none ac-ok", role: "img", "aria-label": "Nothing to show" }, icon("circle-check"));
    blocks.push(el("section", { class: "ac-group", id: "ac-" + g },
      rows.length ? el("div", { class: "ac-wrap" }, el("div", { class: "ac-scroll" }, table(g, label, rows, accts))) : none));
  }
  body.replaceChildren(...blocks);
  swipeHints();
  renderBar();
}

// which kind of tool the table shows: MCP servers, plugins or skills, each with how many rows differ
function groupButtons() {
  const only = AC.filter === "attention" || AC.filter === "hidden", rows = D().rows || [];
  $("ac-groups").replaceChildren(...[GROUPS[1], GROUPS[0], GROUPS[2]].map(([g, label]) => {
    const all = rows.filter((r) => r.group === g);
    return el("button", { type: "button", "aria-pressed": String(g === (only ? "mcp" : AC.group)), "data-group": g, disabled: only && g !== "mcp",
      title: all.filter((r) => r.differs).length + " of " + all.length + " differ", click: () => { AC.group = g; render(); } }, label, el("span", { class: "ac-n" }, String(all.filter((r) => r.differs).length)));
  }));
}

// a table wider than its box says so, and the box shows a fade on the side that has more
function swipeHints() {
  for (const w of document.querySelectorAll("#ac-body .ac-wrap")) {
    const sc = w.querySelector(".ac-scroll"), more = sc.scrollWidth > sc.clientWidth + 2;
    const edge = () => sc.classList.toggle("ac-more", more && sc.scrollLeft + sc.clientWidth < sc.scrollWidth - 2);
    sc.onscroll = edge; edge();
  }
}
addEventListener("resize", () => { if (AC.data) swipeHints(); });

// ---- the staged-change bar, as on the Profiles tab

function lines() {
  const list = [...AC.staged.values()], out = [], byProf = {}, byServer = {};
  for (const c of list) {
    if (c.kind === "hide") (byProf[c.profile] = byProf[c.profile] || []).push(c);
    else if (c.kind === "remove") (byServer[c.server] = byServer[c.server] || []).push(c);
  }
  for (const [p, hs] of Object.entries(byProf)) out.push({
    say: "Hide in profile " + p + ": " + hs.map((c) => c.server).join(", ") });
  for (const [srv, rs] of Object.entries(byServer)) out.push({
    say: "Remove " + srv + " from " + rs.map((c) => cmdOf(c.login)).join(", ") });
  for (const c of list) {
    if (c.kind === "show") out.push({ say: "Show in profile " + c.profile + ": " + c.server });
  }
  return out;
}

function renderBar() {
  const old = $("ac-bar");
  if (!AC.staged.size || VIEW().hidden) { if (old) old.remove(); document.body.classList.remove("ac-has-bar"); roomForBar(); return; }
  const ls = lines(), n = AC.staged.size, open = AC.barOpen === null ? !narrow() : AC.barOpen;
  const items = ls.map((x) => el("li", {}, x.say));
  const toggles = el("div", { class: "bar-tg" },
    el("button", { type: "button", class: "linkish", id: "ac-list", "aria-expanded": String(open), click: () => { AC.barOpen = !open; renderBar(); } },
      open ? "Hide" : "Show"));
  const bar = el("div", { class: "st-bar ac-bar" + (old ? "" : " st-new") + (open ? "" : " ac-folded"), id: "ac-bar", role: "region", "aria-label": "Changes not saved" },
    el("b", { class: "bar-t" }, n + (n === 1 ? " change" : " changes")), toggles,
    open ? el("ul", {}, ...items) : null,
    el("div", { class: "bar-btns" }, el("button", { type: "button", class: "act", id: "ac-revert", disabled: AC.busy, click: () => { AC.staged.clear(); render(); } }, "Revert"),
      el("button", { type: "button", class: "act primary", id: "ac-save", disabled: AC.busy, click: save }, AC.busy ? "Saving…" : "Save")));
  if (old) old.replaceWith(bar); else document.body.append(bar);
  document.body.classList.add("ac-has-bar");
  roomForBar();
}

// The bar is fixed at the bottom: the page keeps that much room under its last row, and a row scrolled into view
// stops above the bar, so nothing under it is out of reach.
function roomForBar() {
  const bar = $("ac-bar"), h = bar ? bar.offsetHeight + 24 : 0;
  document.documentElement.style.scrollPaddingBottom = h ? h + "px" : "";
  document.body.style.setProperty("--ac-bar-room", h + "px");
}
addEventListener("resize", roomForBar);

async function save() {
  if (AC.busy || !AC.staged.size) return;
  AC.busy = true; renderBar();
  const sent = [...AC.staged.entries()];
  const changes = sent.map(([, c]) => c).map((c) => c.kind === "remove" ? { kind: "remove", login: c.login, server: c.server } : { kind: c.kind, profile: c.profile, server: c.server });
  try {
    const res = await post("/api/accounts/save", { changes });
    Logic.dropSent(AC.staged, sent);
    const pushErr = (res.done || []).filter((x) => x.pushError).map((x) => "profile " + x.profile + " was committed but not pushed: " + x.pushError);
    const errs = (res.errors || []).concat(pushErr);
    flash("lg-msg", errs.length ? "Saved " + Logic.savedCount(res.done) + ", not saved: " + errs.join("; ") : "Saved", errs.length > 0);
    AC.busy = false;
    await load();
  } catch (e) {
    AC.busy = false;
    flash("lg-msg", "Nothing was saved: " + e.message, true);
    renderBar();
  }
}

// ---- reading, when the tab opens

// "3 minutes ago" for a reading's readAt (seconds)
function ago(t) {
  const m = Math.max(0, Math.round((Date.now() / 1000 - t) / 60));
  return m < 1 ? "just now" : m < 60 ? m + (m === 1 ? " minute ago" : " minutes ago") : m < 1440 ? Math.round(m / 60) + " hours ago" : Math.round(m / 1440) + " days ago";
}
const oldReading = () => (AC.data && AC.data.readAt ? "the reading from " + ago(AC.data.readAt) : "an earlier reading");

async function load() {
  if (AC.loading) { AC.again = true; return; }  // a read asked while one runs (a Save) happens when that one ends
  AC.loading = true;
  closeMenu();
  $("ac-card").hidden = false;
  // The last reading is on disk: it shows at once, with its age, while the live one is read.
  if (!AC.data) {
    try {
      const last = await getJSON("/api/accounts/last");
      if (!last.none) { AC.data = last; AC.note = "Showing " + oldReading() + "; reading again now."; AC.noteBad = false; AC.ticks.clear(); render(); }
    } catch (e) { /* no last reading: the wait below says so */ }
  }
  if (!AC.data) {
    const skel = el("div", { class: "ac-skel", "aria-hidden": "true" }, ...Array.from({ length: 6 }, () => el("div", { class: "ac-skel-row" })));
    $("ac-body").replaceChildren(skel);
  }
  $("ac-refresh").classList.add("ac-busy");
  try {
    AC.data = await getJSON("/api/accounts");
    AC.note = ""; AC.noteBad = false;
    AC.ticks.clear();
    render();
  } catch (e) {
    if (AC.data) { AC.note = "Could not read the logins: " + e.message + ". Showing " + oldReading() + "."; AC.noteBad = true; render(); }
    else $("ac-body").replaceChildren(el("p", { class: "ac-none bad" }, "Could not read the logins: " + e.message));
  } finally {
    AC.loading = false;
    $("ac-refresh").classList.remove("ac-busy");
    if (AC.again) { AC.again = false; load(); }
  }
}

$("ac-refresh").append(icon("refresh-cw"));
$("ac-refresh").addEventListener("click", load);
// app.js calls this when the Compare logins tab opens: the first time it reads, later it only shows the bar again.
window.loadLogins = function () { if (!AC.data) load(); else swipeHints(); renderBar(); };
// Leaving the tab takes the bar away; coming back brings it again. The staged changes stay.
new MutationObserver(() => { closeMenu(); renderBar(); }).observe(VIEW(), { attributes: true, attributeFilter: ["hidden"] });
})();
