"use strict";
// This computer's sessions page: the live Sessions list, and the Profiles, Compare logins and Skills views (profiles.js,
// accounts.js, skills.js, kit.js), served by `sessions ui` (sessions_page.py).
// It reads on open, on focus and after an action, never on a timer, and writes only through POSTs that name a
// session (never a command). Every value reaches the page through textContent.

function el(tag, attrs, ...kids) {
  const n = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v === null || v === undefined || v === false) continue;
    if (k === "class") n.className = v;
    else if (typeof v === "function") n.addEventListener(k.replace(/^on/, ""), v);
    else n.setAttribute(k, v === true ? "" : v);
  }
  for (const c of kids.flat()) if (c !== null && c !== undefined && c !== false) n.append(c.nodeType ? c : String(c));
  return n;
}
const $ = (id) => document.getElementById(id);

// ---------------------------------------------------------------- state words

// One state class and label from what `claude agents --json` calls a state.
const STATES = {
  working: ["work", "working"], busy: ["work", "working"],
  blocked: ["you", "waits on you"], waiting: ["you", "waits on you"], "waits on you": ["you", "waits on you"],
  done: ["done", "done"], failed: ["bad", "failed"], idle: ["idle", "idle"], gone: ["gone", "gone"],
};
function stateOf(s) { return STATES[String(s || "").toLowerCase()] || ["idle", String(s || "unknown")]; }
const clock = (epoch) => new Date(epoch * 1000).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", hour12: false });

// ---------------------------------------------------------------- talking to the server

async function call(path, body) {
  const opts = body === undefined ? {} : { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) };
  const r = await fetch(path, Object.assign({ credentials: "same-origin" }, opts));
  let data = {};
  try { data = await r.json(); } catch (e) { /* a non-JSON answer is reported by its status */ }
  if (!r.ok) throw new Error(data.error || ("request failed (" + r.status + ")"));
  return data;
}

function toast(id, text, bad) {
  const n = $(id);
  n.textContent = text || "";
  n.className = text ? "toast on" + (bad ? " bad" : "") : "toast";
}

// ---------------------------------------------------------------- Sessions

let allRows = [];
let stateFilter = "all";
const stopping = new Set(); // ids whose Stop button waits for its confirming second press

async function openSession(id) {
  try {
    const r = await call("/api/open", { id });
    toast("s-msg", r.message || ("opened " + id));
  } catch (e) { toast("s-msg", e.message, true); }
}

async function stopSession(id) {
  if (!stopping.has(id)) { stopping.add(id); paintSessions(); return; }
  stopping.delete(id);
  try {
    await call("/api/stop", { id });
    toast("s-msg", "stopped " + id);
    await load();
  } catch (e) { toast("s-msg", e.message, true); paintSessions(); }
}

function sessionRow(r) {
  const [cls, label] = stateOf(r.state);
  const confirming = stopping.has(r.id);
  return el("div", { class: "s-grid s-row", "data-id": r.id },
    el("span", { class: "s-dot " + cls, title: label }),
    el("span", { class: "s-c s-name", title: r.name || r.id }, r.name || r.id),
    el("span", { class: "s-c" }, label),
    el("span", { class: "s-c dim hide-n" }, r.where || "—"),
    el("span", { class: "s-c mono dim hide-n", title: r.cwd || "" }, r.cwd || "—"),
    el("span", { class: "s-acts" },
      el("button", { class: "act", type: "button", "data-open": r.id, onclick: () => openSession(r.id) }, "Open"),
      r.kind === "bg" || r.kind === "background" ? el("button", { class: "act danger" + (confirming ? " confirming" : ""), type: "button", "data-stop": r.id, onclick: () => stopSession(r.id) }, confirming ? "Confirm" : "Stop") : null));
}

function paintSessions() {
  const present = [...new Set(allRows.map((r) => stateOf(r.state)[1]))];
  if (stateFilter !== "all" && !present.includes(stateFilter)) stateFilter = "all";
  const choices = ["all", ...present];
  $("s-filter").replaceChildren(...choices.map((s) => el("button", { type: "button", "aria-pressed": String(s === stateFilter),
    onclick: () => { stateFilter = s; paintSessions(); } }, s === "all" ? "All" : s)));
  const rows = allRows.filter((r) => stateFilter === "all" || stateOf(r.state)[1] === stateFilter);
  $("n-sessions").textContent = String(rows.length);
  $("s-rows").replaceChildren(
    el("div", { class: "s-grid s-head" }, el("span"), el("span", null, "Name"), el("span", null, "State"), el("span", { class: "hide-n" }, "Where"),
      el("span", { class: "hide-n" }, "Folder"), el("span")),
    ...(rows.length ? rows.map(sessionRow) : [el("div", { class: "empty" }, "No live sessions.")]));
}

// ---------------------------------------------------------------- loading

function notice(text) {
  const n = $("notices");
  if (!text) return n.replaceChildren();
  n.replaceChildren(el("div", { class: "notice" }, el("span", null, text), el("button", { class: "act", type: "button", onclick: () => load() }, "Retry")));
}

let loading = false, again = false;
async function load() {
  if (loading) { again = true; return; } // a load asked while one runs happens when that one ends
  loading = true;
  try {
    const s = await call("/api/sessions");
    allRows = s.rows || [];
    paintSessions();
    notice("");
    const stamp = $("stamp");
    stamp.className = "live";
    stamp.textContent = "updated " + clock(Date.now() / 1000);
  } catch (e) {
    const stamp = $("stamp");
    stamp.className = "down";
    stamp.textContent = "cannot read";
    notice("Cannot read this computer's sessions: " + e.message);
  } finally {
    loading = false;
    if (again) { again = false; load(); }
  }
}

const VIEWS = ["sessions", "profiles", "logins", "skills"];
// Older links to the comparison, from when it sat inside the Skills tab, open Compare logins.
const VIEW_ALIASES = { accounts: "logins", compare: "logins" };
// Profiles, Compare logins and Skills (start.js, accounts.js, skills.js) read when their tab first opens and on their own Refresh.
function showView(name) {
  name = VIEW_ALIASES[name] || name;
  if (!VIEWS.includes(name)) name = "sessions";
  for (const v of VIEWS) {
    $("view-" + v).hidden = v !== name;
    $("tab-" + v).setAttribute("aria-selected", String(v === name));
  }
  $("tab-" + name).scrollIntoView({ block: "nearest", inline: "nearest" });  // on a phone the tab bar scrolls
  if (name === "profiles" && typeof loadStart === "function" && !ST.data) loadStart();
  if (name === "skills" && typeof window.loadSkills === "function") window.loadSkills();
  if (name === "logins" && typeof window.loadLogins === "function") window.loadLogins();
  if (location.hash.slice(1) !== name) history.replaceState(null, "", "#" + name);
}
for (const v of VIEWS) $("tab-" + v).addEventListener("click", () => showView(v));
addEventListener("DOMContentLoaded", () => { if (location.hash.length > 1) showView(location.hash.slice(1)); });
addEventListener("hashchange", () => { if (location.hash.length > 1) showView(location.hash.slice(1)); });
window.addEventListener("focus", load);
document.addEventListener("visibilitychange", () => { if (document.visibilityState === "visible") load(); });
load();
