"use strict";
// Compare logins (GET /api/accounts, fleet_accounts.py and fleet_cleanup.py), its own tab: one column per Claude login of
// this computer, one row per plugin, MCP server and skill, the rows whose logins do not agree marked, and the
// clean-ups: a "needs sign-in" or "failed" label is a button with what can be done about it, the clean-ups sit in a card
// below the comparison and the logins, one row per login, and every change waits in a bar until Save (POST /api/accounts/save). It reads when its view
// first opens, on Read again and after a Save; nothing polls. Loaded after kit.js and skills.js, so el(), $(), getJSON(),
// post() and flash() are there. Every value reaches the page through textContent, never as markup. The tab sat inside
// Skills until 0.8.2; a tester could not find it there.

(() => {
const AC = { data: null, loading: false, filter: null, group: "mcp", staged: new Map(), busy: false, open: new Set(), ticks: new Map(), details: false, barOpen: null };
const VIEW = () => $("view-logins");
const narrow = () => matchMedia("(max-width: 700px)").matches;
const GROUPS = [["plugin", "Plugins", "Installed for the login, and on or off in its settings."],
  ["mcp", "MCP servers", "What claude mcp list reports for the login, with the servers its settings deny. Press a yellow or red label to fix that one entry."],
  ["skill", "Skills", "How each skill loads for the login."]];
// what each word means, in plain words: the legend above the table and each label's tooltip
const MEANS = { "connected": "works in this login", "needs sign-in": "listed, but nobody signed in, so it gives no tools",
  "failed": "listed, but it does not answer", "absent": "this login does not have it", "hidden": "a profile hides it from its sessions",
  "denied": "this login's settings switch it off", "on": "switched on", "off": "installed but switched off", "not installed": "this login does not have it" };
// word -> tone: ok (has it), mid (has it, but limited), warn (listed but not working), off (lacks it)
const TONE = { "on": "ok", "connected": "ok", "every session": "ok", "name only": "mid", "typed only": "mid",
  "needs sign-in": "warn", "failed": "warn", "warning": "warn", "unknown": "warn",
  "off": "off", "denied": "off", "absent": "off", "not installed": "off" };
const BAD = (w) => w === "needs sign-in" || w === "failed";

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
// hidden for a login: hidden in a profile whose preferred start command uses that login
const hiddenFor = (server, login) => prefOf(login).filter((p) => p.hidden.includes(server)).map((p) => p.name);
const key = (c) => c.kind === "addback" ? "addback|" + c.id : c.kind === "remove" ? "remove|" + c.login + "|" + c.server : c.kind + "|" + c.profile + "|" + c.server;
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
  if (ent && ent.local) out.push({ info: true, t: "Leave it", l: "It is a server on this computer. It answers only while its app runs." });
  const sign = signFor(s, login);
  if (w === "needs sign-in") {
    const kept = pref.map((p) => keepOf(p.name, s)).find(Boolean);
    out.push({ kind: "how", t: "Sign in…", l: isConnector(s) ? "Shows how to connect it on claude.ai. Fleet cannot sign in for you." : "Shows how to sign in with /mcp. Fleet cannot sign in for you.",
      rec: sign ? sign.why : kept ? kept.charAt(0).toUpperCase() + kept.slice(1) + "." : "" });
  }
  const ordered = pref.concat(profiles().filter((p) => !pref.includes(p)));
  for (const p of ordered) {
    if (p.hidden.includes(s)) continue;
    const rec = pref.includes(p) && w === "needs sign-in" && !sign && !keepOf(p.name, s) && !(ent && ent.local)
      ? "Nobody signed in to it, so it gives no tools in sessions of profile " + p.name + "." : "";
    out.push({ kind: "hide", profile: p.name, t: "Hide in profile " + p.name, l: "Sessions in profile " + p.name + " stop listing it. The login keeps it.", rec });
  }
  if (ent) {
    const rm = removeFor(s, login);
    out.push({ kind: "remove", t: "Remove from this login", l: "Deletes the entry from " + login + ", so every folder loses it. Fleet keeps a copy for Add back.",
      rec: rm && !ent.local ? rm.why.split(". ")[0] + "." : "" });
  }
  return out.sort((a, b) => (b.info ? 2 : b.rec ? 1 : 0) - (a.info ? 2 : a.rec ? 1 : 0));
}

function howSteps(server, login) {
  const cmd = cmdOf(login), start = cmd.startsWith("@") ? cmd : "CLAUDE_CONFIG_DIR=" + login + " claude";
  if (isConnector(server)) return ["Open claude.ai in a browser signed in to the account of " + cmd + ".",
    "Go to Settings, then Connectors, and connect " + server.slice("claude.ai ".length) + ".", "Come back here and press Read again."];
  return ["Start Claude with " + start + ".", "Type /mcp, pick " + server + " and press Enter.",
    "Your browser opens the sign-in. When it says done, press Read again here."];
}

// ---- the menu on a label

function closeMenu() { const m = $("ac-menu"); if (m) m.remove(); }
document.addEventListener("mousedown", (e) => { if (!e.target.closest("#ac-menu") && !e.target.closest(".ac-btn")) closeMenu(); });

function placeMenu(m, btn) {
  const rc = btn.getBoundingClientRect(), mw = m.offsetWidth, mh = m.offsetHeight;
  m.style.left = Math.max(8, Math.min(rc.left, innerWidth - mw - 8)) + "px";
  m.style.top = (rc.bottom + mh + 8 < innerHeight ? rc.bottom + 4 : Math.max(8, rc.top - mh - 4)) + "px";
}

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
  const kids = [el("b", {}, a.t, a.rec ? el("span", { class: "ac-rec" }, "Recommended") : null), el("span", { class: "ac-l" }, a.l)];
  if (a.rec) kids.push(el("span", { class: "ac-l ac-why" }, "Why: " + a.rec));
  if (a.info) return el("div", { class: "ac-mi ac-info" }, ...kids);
  return el("button", { type: "button", class: "ac-mi", role: "menuitem", click: () => onPick(a) }, ...kids);
}

function cellMenu(btn, r, login) {
  const head = r.label + " · " + cmdOf(login);
  openMenu(btn, head, actions(r, login).map((a) => item(a, (x) => {
    if (x.kind === "how") return showHow(btn, r.label, login);
    closeMenu();
    if (x.kind === "hide") stage({ kind: "hide", profile: x.profile, server: r.label });
    else if (x.kind === "remove") stage({ kind: "remove", login, server: r.label });
  })));
}

function showHow(btn, server, login) {
  closeMenu();
  const close = el("button", { type: "button", class: "act", click: () => { closeMenu(); btn.focus(); } }, "Close");
  const m = el("div", { class: "ac-menu", id: "ac-menu", role: "dialog", "aria-label": "How to sign in to " + server },
    el("div", { class: "ac-menu-h" }, "Sign in to " + server + " for " + cmdOf(login)),
    el("p", { class: "ac-how-lead" }, "You do this step, once. Fleet cannot sign in for you."),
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

const tag = (word, cls) => el("span", { class: "ac-tag " + (cls || "ac-" + (TONE[word] || "mid")), title: MEANS[word] || "" }, word);
// a staged cell: pressing it again takes the change back
function stagedTag(word, c, was) {
  const b = el("button", { type: "button", class: "ac-tag ac-staged ac-unstage", title: "Press to take this change back", "aria-label": word + ": press to take this change back" }, word);
  b.addEventListener("click", () => unstage(c));
  return el("td", { class: "ac-cell" }, b, el("span", { class: "ac-was" }, was));
}

function mcpCell(r, login) {
  const w = r.cells[login] || "unknown", s = r.label;
  const pend = [...AC.staged.values()].find((c) => c.server === s && ((c.kind === "remove" && c.login === login) || (c.kind === "hide" && prefOf(login).some((p) => p.name === c.profile))));
  if (pend) return stagedTag(pend.kind === "hide" ? "will hide" : "will remove", pend, w);
  const hid = hiddenFor(s, login);
  if (hid.length && w !== "absent") {
    const showing = AC.staged.has(key({ kind: "show", profile: hid[0], server: s }));
    if (showing) return stagedTag("will show again", { kind: "show", profile: hid[0], server: s }, "hidden in " + hid[0]);
    const b = el("button", { type: "button", class: "ac-tag ac-off ac-btn", "aria-haspopup": "menu", "aria-label": "hidden in profile " + hid[0] + ": " + s + " for " + login + ". Open actions" }, "hidden");
    b.addEventListener("click", () => hiddenMenu(b, r, hid[0]));
    return el("td", { class: "ac-cell" }, b, el("span", { class: "ac-was" }, w + " · profile " + hid[0]));
  }
  if (!BAD(w)) return el("td", { class: "ac-cell" }, tag(w));
  const b = el("button", { type: "button", class: "ac-tag ac-" + (TONE[w] || "mid") + " ac-btn", title: MEANS[w] + ". Press for what you can do", "aria-haspopup": "menu", "aria-label": w + ": " + s + " for " + login + ". Open actions" }, w);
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
  const opts = [["attention", "Needs attention (" + att + ")"]];
  if (hid) opts.push(["hidden", "Hidden (" + hid + ")"]);
  opts.push(["diff", "Only differences"], ["all", "Everything"]);
  if (AC.filter === "hidden" && !hid) AC.filter = "diff";
  $("ac-only").replaceChildren(...opts.map(([v, label]) => el("button", { type: "button", "aria-pressed": String(AC.filter === v),
    click: () => { AC.filter = v; render(); } }, label)));
}

function table(g, label, rows, accts) {
  const head = el("tr", {}, el("th", { class: "ac-name", scope: "col" }, "Name"),
    ...accts.map((a) => {
      const p = prefOf(a.name).map((x) => "profile " + x.name).join(", ");
      const about = (D().about || {})[a.name];
      return el("th", { scope: "col", title: a.shared.length ? "Turning a plugin on or off here also does it for " + a.shared.map(cmdOf).join(", ") : a.name },
        el("div", { class: "ac-acct" }, cmdOf(a.name)), about ? el("div", { class: "ac-about" }, about) : null,
        el("div", { class: "ac-also dim" }, a.name + (p ? " · " + p : "")),
        a.shared.length ? el("div", { class: "ac-also dim" }, "same plugin switches as " + a.shared.map(cmdOf).join(", ")) : null);
    }));
  return el("table", { class: "ac-table", "aria-label": label, style: "min-width:" + (160 + 170 * accts.length) + "px" }, el("thead", {}, head),
    el("tbody", {}, ...rows.map((r) => {
      const hid = g === "mcp" ? hiddenIn(r.label) : [];
      return el("tr", { class: r.differs ? "ac-diff" : "", "data-row": r.label },
        el("th", { class: "ac-name", scope: "row" }, el("div", { class: "ac-t" }, r.label),
          r.sub ? el("div", { class: "ac-sub dim" }, r.sub) : null,
          hid.length ? el("div", { class: "ac-sub dim" }, "hidden in profile " + hid.join(", ")) : null),
        ...accts.map((a) => g === "mcp" ? mcpCell(r, a.name) : cell(r.cells[a.name] || "unknown")));
    })));
}

function render() {
  const d = AC.data, body = $("ac-body");
  if (!d) return;
  if (!AC.filter) AC.filter = "diff";
  filterButtons();
  $("n-differ").textContent = d.differ + (d.differ === 1 ? " row differs" : " rows differ") + " between logins";
  $("ac-count-say").textContent = "Needs attention counts the tools that do not work in some login. Only differences shows every row where the logins disagree, working or not.";
  groupButtons();
  $("ac-notes").replaceChildren(...(d.readAt ? [el("p", { class: "dim" }, "Read " + ago(d.readAt) + ".")] : []), ...(d.notes || []).map((n) => el("p", { class: "dim" }, n)));
  const accts = d.accounts || [], blocks = [legend()];
  const only = AC.filter === "attention" || AC.filter === "hidden";
  for (const [g, label, hint] of GROUPS) {
    if (g !== (only ? "mcp" : AC.group)) continue;
    const all = (d.rows || []).filter((r) => r.group === g);
    const rows = AC.filter === "attention" ? all.filter(needsAttention) : AC.filter === "hidden" ? all.filter(isHidden)
      : AC.filter === "diff" ? all.filter((r) => r.differs) : all;
    blocks.push(el("section", { class: "ac-group", id: "ac-" + g },
      el("p", { class: "ac-hint dim" }, hint),
      rows.length ? el("div", { class: "ac-wrap" }, el("p", { class: "ac-swipe", hidden: true }, "Swipe sideways to see every login →"),
        el("div", { class: "ac-scroll" }, table(g, label, rows, accts)))
        : el("p", { class: "ac-none dim" }, AC.filter === "attention" ? "Nothing needs attention." : all.length ? "Every login agrees." : "None.")));
  }
  if (only) blocks.push(el("p", { class: "ac-none dim" }, "Plugins and skills have nothing to fix here: press Only differences or Everything to compare them."));
  body.replaceChildren(...blocks);
  swipeHints();
  renderLogins();
  renderSuggestions();
  renderRemoved();
  renderBar();
}

// which kind of tool the table shows: MCP servers, plugins or skills, each with how many rows differ
function groupButtons() {
  const only = AC.filter === "attention" || AC.filter === "hidden", rows = D().rows || [];
  $("ac-groups").replaceChildren(...[GROUPS[1], GROUPS[0], GROUPS[2]].map(([g, label]) => {
    const all = rows.filter((r) => r.group === g);
    return el("button", { type: "button", "aria-pressed": String(g === (only ? "mcp" : AC.group)), "data-group": g, disabled: only && g !== "mcp",
      click: () => { AC.group = g; render(); } }, label + " · " + all.filter((r) => r.differs).length + " of " + all.length + " differ");
  }));
}

// ---- the logins: one small card each

function renderLogins() {
  const d = D(), rows = (d.rows || []).filter((r) => r.group === "mcp");
  $("lg-n").textContent = String((d.accounts || []).length);
  $("lg-body").replaceChildren(...(d.accounts || []).map((a) => {
    const ok = rows.filter((r) => r.cells[a.name] === "connected").length, si = rows.filter((r) => r.cells[a.name] === "needs sign-in").length;
    const prof = prefOf(a.name).map((p) => p.name).join(", ");
    return el("div", { class: "lg-login", "data-login": a.name },
      el("div", { class: "lg-lh" }, el("code", {}, cmdOf(a.name)), el("span", { class: "dim" }, a.name)),
      el("p", { class: "dim" }, (d.about || {})[a.name] || ""),
      el("dl", {}, el("dt", {}, "Default login of profiles"), el("dd", {}, prof || "none"),
        el("dt", {}, "Settings shared with"), el("dd", {}, a.shared.length ? a.shared.map(cmdOf).join(", ") : "none"),
        el("dt", {}, "MCP servers"), el("dd", {}, ok + " connected, " + si + " need a sign-in")));
  }));
}

function legend() {
  const words = ["connected", "needs sign-in", "failed", "absent", "hidden"];
  return el("div", { class: "ac-legend", "aria-label": "What the labels mean" },
    ...words.map((w) => el("span", { class: "ac-leg" }, tag(w, w === "hidden" ? "ac-off" : ""), el("span", {}, MEANS[w]))));
}

// a table wider than its box says so, and the box shows a fade on the side that has more
function swipeHints() {
  for (const w of document.querySelectorAll("#ac-body .ac-wrap")) {
    const sc = w.querySelector(".ac-scroll"), more = sc.scrollWidth > sc.clientWidth + 2;
    w.querySelector(".ac-swipe").hidden = !more;
    const edge = () => sc.classList.toggle("ac-more", more && sc.scrollLeft + sc.clientWidth < sc.scrollWidth - 2);
    sc.onscroll = edge; edge();
  }
}
addEventListener("resize", () => { if (AC.data) swipeHints(); });

// ---- the clean-ups: one row per login, built from the suggestions

function hideMany(s) {
  if (!AC.ticks.has(s.id)) AC.ticks.set(s.id, new Map(s.items.map((i) => [i.name, !i.keep])));
  const ticks = AC.ticks.get(s.id), n = [...ticks.values()].filter(Boolean).length, isOpen = AC.open.has(s.id);
  const done = s.items.every((i) => !ticks.get(i.name) || staged({ kind: "hide", profile: s.profile, server: i.name })) && n > 0;
  const toggle = el("button", { type: "button", class: "act", "aria-expanded": String(isOpen), "data-pick": s.profile,
    click: () => { isOpen ? AC.open.delete(s.id) : AC.open.add(s.id); render(); } }, isOpen ? "Close the list" : "Choose which to hide…");
  const mine = s.items.map((i) => ({ kind: "hide", profile: s.profile, server: i.name })).filter(staged);
  const kids = [el("div", { class: "cu-acts" }, toggle, done || mine.length ? el("button", { type: "button", class: "act cu-undo", "data-unstage-hide": s.profile,
    click: () => unstage(...mine), "aria-label": mine.length + " staged. Press to undo" }, "Staged · undo") : null)];
  if (isOpen) {
    const list = s.items.map((i) => {
      const cb = el("input", { type: "checkbox", "aria-label": i.name });
      cb.checked = !!ticks.get(i.name);
      cb.addEventListener("change", () => { ticks.set(i.name, cb.checked); render(); });
      return el("label", {}, cb, el("span", {}, i.name, i.keep ? el("span", { class: "cu-keep" }, "kept: " + (s.keepWhy || "on the keep list")) : null));
    });
    kids.push(el("div", { class: "cu-pick" },
      el("div", { class: "cu-pick-h" }, el("b", {}, "Hide in profile " + s.profile), el("span", { class: "dim" }, n + " of " + s.items.length + " ticked"), el("span", { class: "grow" }),
        el("button", { type: "button", class: "act", click: () => { for (const k of ticks.keys()) ticks.set(k, true); render(); } }, "Tick all"),
        el("button", { type: "button", class: "act primary", disabled: n === 0, "data-stage-hide": s.profile, click: () => {
          AC.open.delete(s.id);
          stage(...s.items.filter((i) => ticks.get(i.name) && !staged({ kind: "hide", profile: s.profile, server: i.name })).map((i) => ({ kind: "hide", profile: s.profile, server: i.name })));
        } }, "Stage " + n + " to hide")),
      el("div", { class: "cu-list" }, ...list)));
  }
  return kids;
}

function removeMany(s) {
  const cs = s.logins.map((l) => ({ kind: "remove", login: l, server: s.server })), done = cs.every(staged);
  return [el("div", { class: "cu-acts" }, el("button", { type: "button", class: "act" + (done ? " cu-undo" : ""), "data-stage-remove": s.server,
    click: () => done ? unstage(...cs) : stage(...cs.filter((c) => !staged(c))) },
    done ? "Staged · undo" : "Stage removing " + s.server + " from " + s.logins.length + (s.logins.length === 1 ? " login" : " logins")))];
}

function renderSuggestions() {
  const card = $("cu-card"), list = sugg();
  card.hidden = !list.length;
  if (!list.length) return;
  const multi = list.filter((s) => s.kind === "remove-many"), per = list.filter((s) => s.kind !== "remove-many");
  const order = logins().filter((l) => per.some((s) => s.login === l)), rows = [];
  for (const l of order) {
    const mine = per.filter((s) => s.login === l), signs = mine.filter((s) => s.kind === "sign-in"), hide = mine.find((s) => s.kind === "hide-many");
    const hk = hide ? hideMany(hide) : [];
    const chips = signs.map((s) => el("button", { type: "button", class: "cu-chip", "data-kind": "sign-in", "aria-expanded": String(AC.open.has(s.id)), title: s.why,
      click: () => { AC.open.has(s.id) ? AC.open.delete(s.id) : AC.open.add(s.id); render(); } }, s.server));
    rows.push(el("tr", { class: "cu-row", "data-login": l },
      el("th", { scope: "row" }, el("code", {}, cmdOf(l)), el("div", { class: "dim cu-sub" }, prefOf(l).map((p) => "profile " + p.name).join(", "))),
      el("td", {}, ...(chips.length ? chips : [el("span", { class: "dim" }, "none")])),
      el("td", {}, hide ? el("span", {}, hide.items.length + " listed server" + (hide.items.length === 1 ? "" : "s") + " in profile " + hide.profile,
        hide.items.some((i) => i.keep) ? el("span", { class: "dim cu-sub" }, hide.items.filter((i) => i.keep).length + " kept: " + (hide.keepWhy || "on the keep list")) : null)
        : el("span", { class: "dim" }, "none")),
      el("td", { class: "cu-act" }, ...(hk[0] ? [hk[0]] : []))));
    for (const s of signs.filter((x) => AC.open.has(x.id)))
      rows.push(el("tr", { class: "cu-extra" }, el("td", { colspan: "4" }, el("div", { class: "cu-how" }, el("b", {}, s.server + ": you do this step, once. Fleet cannot sign in for you."),
        el("ol", {}, ...howSteps(s.server, s.login).map((t) => el("li", {}, t)))))));
    if (hk[1]) rows.push(el("tr", { class: "cu-extra" }, el("td", { colspan: "4" }, hk[1])));
  }
  $("cu-n").textContent = String(order.length + multi.length);
  const many = multi.map((s) => el("div", { class: "cu-multi", "data-kind": "remove-many" }, el("span", {}, el("b", {}, s.server), " is an entry of " + s.logins.map(cmdOf).join(", ") + ". " + s.why), ...removeMany(s)));
  $("cu-body").replaceChildren(
    ...(rows.length ? [el("div", { class: "cu-scroll" }, el("table", { class: "cu-table", "aria-label": "Clean-ups per login" },
      el("thead", {}, el("tr", {}, el("th", { scope: "col" }, "Login"), el("th", { scope: "col" }, "Needs a sign-in you do"), el("th", { scope: "col" }, "Can be hidden in its profile"), el("th", { scope: "col" }))),
      el("tbody", {}, ...rows)))] : []), ...many);
}

// Removed by Fleet: always shown, so Add back can be found before anything is removed
function renderRemoved() {
  const gone = (AC.data && AC.data.removed) || [], soon = [...AC.staged.values()].filter((c) => c.kind === "remove");
  $("rm-n").textContent = gone.length ? String(gone.length) : "";
  const pending = soon.length ? el("ul", { class: "cu-gone rm-soon", "aria-label": "Staged removals" }, ...soon.map((c) =>
    el("li", {}, el("span", {}, el("b", {}, c.server), " from " + cmdOf(c.login)), el("span", { class: "rm-later" }, "will be listed here after Save, with Add back")))) : null;
  $("rm-body").replaceChildren(...(pending ? [pending] : []), gone.length
    ? el("div", { class: "cu-item rm-item" }, el("p", {}, "Fleet keeps a copy of each entry it removed. Add back puts it back in its login."),
      el("ul", { class: "cu-gone" }, ...gone.map((g) => {
        const c = { kind: "addback", id: g.id, login: g.login, server: g.name }, on = staged(c);
        return el("li", {}, el("span", {}, el("b", {}, g.name), " from " + cmdOf(g.login) + (g.at ? ", " + new Date(g.at * 1000).toLocaleDateString() : "")),
          el("button", { type: "button", class: "act" + (on ? " cu-undo" : ""), "data-addback": g.name, click: () => on ? unstage(c) : stage(c) }, on ? "Staged · undo" : "Add back"));
      })))
    : el("p", { class: "rm-empty dim" }, soon.length ? "Nothing removed yet." : "Nothing removed yet. Whatever you remove shows up here, with Add back."));
}

// ---- the staged-change bar, as on the Profiles tab

// Each line says the change in plain words. Undo says how to take it back after Save. The technical line (what is
// written where) shows under Details.
const W = (t) => el("span", { class: "w" }, el("b", {}, "Writes: "), t);
const U = (t) => el("span", { class: "u" }, el("b", {}, "Undo after Save: "), t);
const whose = (login) => cmdOf(login) + ((D().about || {})[login] ? " (" + D().about[login].split(/[.,]/)[0] + ")" : "");

function lines() {
  const list = [...AC.staged.values()], out = [], byProf = {}, byServer = {};
  for (const c of list) {
    if (c.kind === "hide") (byProf[c.profile] = byProf[c.profile] || []).push(c);
    else if (c.kind === "remove") (byServer[c.server] = byServer[c.server] || []).push(c);
  }
  for (const [p, hs] of Object.entries(byProf)) out.push({
    say: hs.length === 1 ? "Hide " + hs[0].server + " from sessions in profile " + p + "."
      : "Hide " + hs.length + " tools from sessions in profile " + p + ": " + hs.map((c) => c.server).join(", ") + ".",
    w: hs.length + (hs.length === 1 ? " line" : " lines") + " into deniedMcpServers of profile " + p + "'s settings file, then one commit",
    u: "pick Hidden above, press a “hidden” label and choose Show again" });
  for (const [srv, rs] of Object.entries(byServer)) out.push({
    say: "Remove " + srv + " from " + (rs.length === 1 ? whose(rs[0].login) : rs.length + " logins: " + rs.map((c) => cmdOf(c.login)).join(", ")) + ".",
    w: rs.map((c) => "claude mcp remove " + srv + " -s user, for " + c.login).join("; ") + ". Fleet keeps a copy first",
    u: "press Add back under Removed by Fleet, at the bottom of this page" });
  for (const c of list) {
    if (c.kind === "show") out.push({ say: "Show " + c.server + " again in sessions in profile " + c.profile + ".",
      w: "its line goes from deniedMcpServers of profile " + c.profile + "'s settings file, then a commit", u: "hide it again from its label" });
    if (c.kind === "addback") out.push({ say: "Put " + c.server + " back in " + whose(c.login) + ".",
      w: "the kept copy back into " + c.login + "/.claude.json", u: "remove it again from its label" });
  }
  return out;
}

function renderBar() {
  const old = $("ac-bar");
  if (!AC.staged.size || VIEW().hidden) { if (old) old.remove(); document.body.classList.remove("ac-has-bar"); roomForBar(); return; }
  const ls = lines(), n = AC.staged.size, open = AC.barOpen === null ? !narrow() : AC.barOpen;
  const items = ls.map((x) => el("li", {}, x.say, U(x.u), AC.details ? W(x.w) : null));
  const toggles = el("div", { class: "bar-tg" },
    el("button", { type: "button", class: "linkish", id: "ac-list", "aria-expanded": String(open), click: () => { AC.barOpen = !open; renderBar(); } },
      open ? "Hide the list" : "Show the " + (n === 1 ? "change" : n + " changes")),
    open ? el("button", { type: "button", class: "linkish", id: "ac-details", "aria-pressed": String(AC.details), click: () => { AC.details = !AC.details; renderBar(); } },
      AC.details ? "Hide details" : "Details") : null);
  const bar = el("div", { class: "st-bar ac-bar" + (old ? "" : " st-new") + (open ? "" : " ac-folded"), id: "ac-bar", role: "region", "aria-label": "Changes not saved" },
    el("b", { class: "bar-t" }, n + (n === 1 ? " change waits" : " changes wait") + ". Nothing is written until you press Save."), toggles,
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
  const changes = [...AC.staged.values()].map((c) => c.kind === "addback" ? { kind: "addback", id: c.id }
    : c.kind === "remove" ? { kind: "remove", login: c.login, server: c.server } : { kind: c.kind, profile: c.profile, server: c.server });
  try {
    const res = await post("/api/accounts/save", { changes });
    AC.staged.clear();
    const pushErr = (res.done || []).filter((x) => x.pushError).map((x) => "profile " + x.profile + " was committed but not pushed: " + x.pushError);
    const errs = (res.errors || []).concat(pushErr);
    flash("lg-msg", errs.length ? "Saved " + (res.done || []).length + ", not saved: " + errs.join("; ") : "Saved. Reading the logins again…", errs.length > 0);
    AC.busy = false;
    await load();
  } catch (e) {
    AC.busy = false;
    flash("lg-msg", "Nothing was saved: " + e.message, true);
    renderBar();
  }
}

// ---- reading, when the tab opens

function ago(t) {
  const m = Math.round((Date.now() / 1000 - t) / 60);
  if (m < 1) return "less than a minute ago";
  if (m < 60) return m + (m === 1 ? " minute ago" : " minutes ago");
  const h = Math.round(m / 60);
  return h < 24 ? h + (h === 1 ? " hour ago" : " hours ago") : Math.round(h / 24) + " days ago";
}

async function load() {
  if (AC.loading) return;
  AC.loading = true;
  closeMenu();
  $("ac-card").hidden = false;
  const say = (text) => el("p", { class: "ac-loading", role: "status" }, el("span", { class: "ac-spin", "aria-hidden": "true" }), el("span", {}, text));
  // The last reading is on disk: it shows at once, with its age, while the live one is read.
  if (!AC.data) {
    try {
      const last = await getJSON("/api/accounts/last");
      if (!last.none) { AC.data = last; AC.ticks.clear(); render(); }
    } catch (e) { /* no last reading: the wait below says so */ }
  }
  if (!AC.data) {
    const skel = el("div", { class: "ac-skel", "aria-hidden": "true" }, ...Array.from({ length: 6 }, () => el("div", { class: "ac-skel-row" })));
    $("ac-body").replaceChildren(legend(), say("Reading the tools of every login. This takes about ten seconds."), skel);
  } else {
    $("ac-notes").replaceChildren(say(AC.data.readAt ? "Showing the reading from " + ago(AC.data.readAt) + ". Reading the logins again…" : "Reading the logins again…"));
  }
  try {
    AC.data = await getJSON("/api/accounts");
    AC.ticks.clear();
    render();
  } catch (e) {
    if (AC.data) $("ac-notes").replaceChildren(el("p", { class: "ac-none bad" }, "Could not read the logins again: " + e.message + ". Showing the reading from " + (AC.data.readAt ? ago(AC.data.readAt) : "earlier") + "."));
    else $("ac-body").replaceChildren(el("p", { class: "ac-none bad" }, "Could not read the logins: " + e.message));
  } finally {
    AC.loading = false;
  }
}

$("ac-refresh").addEventListener("click", load);
renderRemoved();
$("ac-body").replaceChildren(legend(), el("p", { class: "ac-none dim" }, "Open this tab to read the logins."));
// app.js calls this when the Compare logins tab opens: the first time it reads, later it only shows the bar again.
window.loadLogins = function () { if (!AC.data) load(); else swipeHints(); renderBar(); };
// Leaving the tab takes the bar away; coming back brings it again. The staged changes stay.
new MutationObserver(() => { closeMenu(); renderBar(); }).observe(VIEW(), { attributes: true, attributeFilter: ["hidden"] });
})();
