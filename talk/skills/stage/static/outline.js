// The text alternative of a board: what a screen reader (or the call page's "Read the board as text") gets of a board
// that is drawn. Pure: it reads the DOM the board already holds and writes nothing. A table is read row by row with
// its column names; any other board is the list of arrows or values the server drew for it (.vz-reading, .m-reading), else
// its keyed parts (nodes, boxes, steps, slide parts) in order. A world board is a frame the box cannot read into: its
// entities and the parts inside them come as lists ({id, name, parent} and {key, name}), read in the world's shape.
const MAX_LINES = 200;
const clean = (s) => String(s || "").replace(/\s+/g, " ").trim();

export function outlineOf(box, world) {
  if (world) return { kind: "world", head: [], lines: worldLines(world).slice(0, MAX_LINES) };
  if (!box) return { kind: "", head: [], lines: [] };
  const tables = [...box.querySelectorAll("table")];
  if (tables.length) {
    const heads = tables.map((t) => [...t.querySelectorAll("thead th")].map((c) => clean(c.textContent)));
    const lines = tables.flatMap((table, k) => [...table.querySelectorAll("tbody tr")].map((tr) => [...tr.children].map((c, i) => {
      const t = clean(c.textContent);
      return heads[k][i] && t ? `${heads[k][i]}: ${t}` : t;
    }).filter(Boolean).join("; ")));
    return { kind: "table", head: heads[0], lines: lines.slice(0, MAX_LINES) };
  }
  const lines = [], seen = new Set();
  const add = (t) => { t = clean(t); if (t && !seen.has(t)) { seen.add(t); lines.push(t); } };
  for (const li of box.querySelectorAll(".vz-reading li, .m-reading li")) add(li.textContent);  // the server's own sentences, when it made them
  if (!lines.length) for (const el of box.querySelectorAll("[data-key]")) {
    if (/^(edge|route|zone|mode):/.test(el.dataset.key || "")) continue;
    if (el.getAttribute("aria-hidden") === "true") continue;   // a compare board's empty place
    add(el.getAttribute("aria-label") || el.textContent);      // a sequence's step says who calls whom there, its words alone do not
  }
  if (!lines.length) for (const li of box.querySelectorAll(".ln, .klist li")) add(li.textContent);   // code, key points: a line each
  if (!lines.length) add(box.textContent);
  return { kind: "board", head: [], lines: lines.slice(0, MAX_LINES) };
}

// A world: each entity, then the parts inside it, then the entities inside it, depth first in the world's order. A
// line names its place from the top ("Store: Gate: The steps"), so a line heard alone still says where it is.
function worldLines({ entities = [], parts = [] }) {
  const ents = entities.filter((e) => e && e.id != null), byId = new Map(ents.map((e) => [String(e.id), e]));
  const kids = new Map(), top = [];
  for (const e of ents) {
    const up = e.parent != null && byId.has(String(e.parent)) ? String(e.parent) : null;
    if (up) { if (!kids.has(up)) kids.set(up, []); kids.get(up).push(e); } else top.push(e);
  }
  const inside = new Map();   // an entity's own parts: a key is id#part or id/node; the entity's own key is not a part
  for (const p of parts) {
    const key = String(p?.key ?? ""), id = key.split(/[#/]/)[0];
    if (!byId.has(id) || key === id) continue;
    if (!inside.has(id)) inside.set(id, []);
    inside.get(id).push(clean(p.name) || key.slice(id.length + 1));
  }
  const lines = [], seen = new Set();
  const walk = (e, path) => {
    const id = String(e.id);
    if (seen.has(id)) return;   // a parent loop is read once
    seen.add(id);
    const here = [...path, clean(e.name) || id];
    lines.push(here.join(": "));
    for (const name of new Set(inside.get(id) || [])) lines.push([...here, name].join(": "));
    for (const k of kids.get(id) || []) walk(k, here);
  };
  for (const e of top) walk(e, []);
  for (const e of ents) walk(e, []);   // an entity caught in a parent loop still gets read
  return lines;
}
