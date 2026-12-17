// A build-up board with an `editor` section, drawn by webcompanion's BuildupEditor (buildup-editor.js): what the stage
// needs beside the mount itself, which is in stage.js. A built file without the section is drawn by buildup.js, as cards.
import { w, wn } from "./words.js";

let ready = null;
// buildup-editor.js is webcompanion's, served beside the stage's files. null: it did not load.
export function editorReady() {
  ready ||= import("./buildup-editor.js").then(() => globalThis.BuildupEditor || null, () => { ready = null; return null; });
  return ready;
}
export const hasEditor = (src) => src.format === "buildup" && !!src.built?.editor && !!src.built.steps?.length;

// ---- The words ----------------------------------------------------------------------------------
// The editor asks for every word it shows by its own key; the stage answers from words.js (`bu.<key>`).
const COUNTED = { same: "n", add: "n", remove: "n", change: "n", addAt: "n", removeAt: "n", changeAt: "n",
  replace: "take", replaceAt: "take", more: "n", folded: "n" };
const END_PARTS = ["shown", "folded", "same", "rest"];

// `space` false: Space does not reach the board, so the hint does not name it.
export function editorWords(key, vars = {}, space = true) {
  if (key in COUNTED) return wn("bu." + key, vars[COUNTED[key]], vars);
  if (key === "hint" && !space) return w("bu.hint.nospace");
  if (key === "where" && !vars.n) return "";   // a new file before its first lines: no counter (stage.css hides it)
  if (key === "upNext" && vars.name) return w("bu.upNext.named", vars);
  if (key === "nowMove") return vars.what.charAt(0).toUpperCase() + vars.what.slice(1);
  if (key === "end") {
    const c = vars.counts || {};
    const parts = END_PARTS.filter((k) => c[k]).map((k) => w("bu.end." + k, { n: c[k] })).join(", ");
    const lines = wn("bu.lines", END_PARTS.reduce((sum, k) => sum + (c[k] || 0), 0));
    const said = w("bu.end", { lines, files: wn("bu.files", c.files || 0), parts });
    return vars.proposed ? `${said} ${w("bu.end.proposed")}` : said;
  }
  return w("bu." + key, vars);
}

// ---- A point ------------------------------------------------------------------------------------
// Where a point's frame puts the editor. `id` is the frame's key without `part:` (before, rest, 3, 3b) and `lines` the
// first and last line pointed at, by the numbers the gutter shows with that step in. A tab after the first with no line
// named goes to its file's first change of the step, which also brings the file to the front. A point at a step with a
// `was` field and no line named stands on its first reference tab ("old code") with that range pointed, as the editor
// does when the step's reason opens; the step's was rows and its other tabs are in as with any point.
export function pointOf(built, id, lines) {
  const steps = built.steps || [];
  if (id === "before") return { step: 0 };
  if (id === "rest") return { step: steps.length };
  const m = /^step:(\d+)([a-z]?)$/.exec(id);
  if (!m) return null;
  const step = +m[1], tab = m[2] ? m[2].charCodeAt(0) - 97 : 0;
  const path = steps[step - 1]?.files?.[tab]?.path;
  if (path === undefined) return null;
  const was = (built.editor?.steps?.[step - 1]?.was || [])[0], ref = was && built.editor.files[was.file];
  if (!lines && !tab && ref && Array.isArray(was.lines)) return { step, lines: was.lines, path: ref.path };
  if (!lines && tab) {
    const file = built.editor.files.findIndex((f) => f.path === path);
    const move = (built.editor.steps[step - 1]?.moves || []).find((x) => x.file === file);
    if (move) lines = [move.at, move.at + Math.max(move.put.length, 1) - 1];
  }
  return { step, lines, path };
}

// ---- The step over a reload ---------------------------------------------------------------------
// sessionStorage is the tab's: a reload of the page keeps it, another tab starts before the change.
const at = (name) => `stage.build:${window.WebCompanion?.api?.BASE || ""}:${name}`;
function hash(text) {
  let h = 5381;
  for (let i = 0; i < text.length; i++) h = (h * 33 + text.charCodeAt(i)) | 0;
  return h;
}
// What says a saved step belongs to this build-up and not to one rebuilt since.
export const buildId = (built) => `${built.steps.length}:${hash(JSON.stringify(built.editor))}`;

export function readStep(name, id) {
  try {
    const saved = JSON.parse(sessionStorage.getItem(at(name)));
    return saved && saved.id === id ? saved : null;
  } catch { return null; }
}
export function keepStep(name, saved) {
  try { sessionStorage.setItem(at(name), JSON.stringify(saved)); } catch {}
}
// Whether the last stage:build this page posted named a board, so a page loaded again can say there is none now.
export function builtInFront(on) {
  try {
    if (on === undefined) return sessionStorage.getItem(at("")) === "1";
    if (on) sessionStorage.setItem(at(""), "1"); else sessionStorage.removeItem(at(""));
  } catch {}
  return false;
}
