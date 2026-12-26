// From two texts and git's changed ranges to the rows a page draws. No DOM here: tests run it under node.

import IMPORTS from "./imports.json" with { type: "json" };

export function splitLines(text) {
  const lines = text.split("\n");
  if (lines[lines.length - 1] === "") lines.pop();
  return lines;
}

// [{l, r, t}]: 1-based line numbers or 0 for no line on that side; t is "same", "mod", "del" or "add".
export function align(leftCount, rightCount, hunks) {
  const rows = [];
  let l = 1, r = 1;
  const same = (toL) => { while (l < toL) rows.push({ l: l++, r: r++, t: "same" }); };
  for (const [ls, lc, rs, rc] of hunks) {
    same(ls);
    r = rs;
    for (let i = 0; i < Math.max(lc, rc); i++) {
      const row = { l: i < lc ? ls + i : 0, r: i < rc ? rs + i : 0 };
      row.t = row.l && row.r ? "mod" : row.l ? "del" : "add";
      rows.push(row);
    }
    l = ls + lc; r = rs + rc;
  }
  while (l <= leftCount || r <= rightCount) rows.push({ l: l <= leftCount ? l++ : 0, r: r <= rightCount ? r++ : 0, t: "same" });
  return rows;
}

// The lines (from 1) that import something, a statement over several lines included. push.py's import_lines does the same.
export function importLines(lines, lang) {
  const out = new Set(), rule = IMPORTS[lang];
  if (!rule) return out;
  const start = new RegExp(rule.start), has = new RegExp(rule.has || "");
  for (let i = 0; i < lines.length; i++) {
    if (!start.test(lines[i])) continue;
    let depth = 0, seen = false, end = i;
    for (let j = i; j < Math.min(lines.length, i + 200); j++) {
      depth += (lines[j].match(/[({]/g) || []).length - (lines[j].match(/[)}]/g) || []).length;
      seen ||= has.test(lines[j]);
      if (depth <= 0 && seen) { end = j; break; }
    }
    for (; i < end; i++) out.add(i + 1);
    out.add(end + 1);
  }
  return out;
}

// Marks the rows of a file's imports with `fold`: the index of the first row of their block. Blank rows between imports belong to it,
// and a changed blank row at its ends stays visible but is no change (`quiet`).
export function foldImports(rows, left, right, lang) {
  const l = importLines(left, lang), r = importLines(right, lang);
  const is = (row) => (l.has(row.l) || r.has(row.r)) && (!row.l || l.has(row.l) || !left[row.l - 1].trim()) && (!row.r || r.has(row.r) || !right[row.r - 1].trim());
  const blank = (row) => (!row.l || !left[row.l - 1].trim()) && (!row.r || !right[row.r - 1].trim());
  for (let i = 0; i < rows.length; i++) {
    if (!is(rows[i])) continue;
    let a = i, b = i;
    for (let j = i + 1; j < rows.length && (is(rows[j]) || blank(rows[j])); j++) if (is(rows[j])) b = j;
    for (let j = a - 1; j >= 0 && rows[j].t !== "same" && blank(rows[j]); j--) rows[j].quiet = true;
    for (let j = b + 1; j < rows.length && rows[j].t !== "same" && blank(rows[j]); j++) rows[j].quiet = true;
    for (let j = a; j <= b; j++) rows[j].fold = a;
    i = b;
  }
  return rows;
}

// Imports are managed by the editor, so a change of theirs is none for the reader.
export const isChange = (row) => row.t !== "same" && row.fold === undefined && !row.quiet;

// The first row of each run of changed rows.
export function changes(rows) {
  return rows.map((row, i) => (isChange(row) && (i === 0 || !isChange(rows[i - 1])) ? i : -1)).filter((i) => i >= 0);
}

const words = (s) => s.match(/\w+|\s+|[^\w\s]/g) || [];

// The character ranges that differ between two lines: {l: [[from, to]], r: [...]}; null when the lines share too little
// for the marks to help.
export function wordDiff(a, b) {
  const x = words(a), y = words(b);
  if (x.length * y.length > 250000) return null;
  const n = x.length, m = y.length, w = m + 1;
  const t = new Uint16Array((n + 1) * w);
  for (let i = n - 1; i >= 0; i--)
    for (let j = m - 1; j >= 0; j--)
      t[i * w + j] = x[i] === y[j] ? t[(i + 1) * w + j + 1] + 1 : Math.max(t[(i + 1) * w + j], t[i * w + j + 1]);
  const l = [], r = [];
  const mark = (list, at, len) => {
    const last = list[list.length - 1];
    if (last && last[1] === at) last[1] = at + len; else list.push([at, at + len]);
  };
  let i = 0, j = 0, p = 0, q = 0, kept = 0;
  while (i < n || j < m) {
    if (i < n && j < m && x[i] === y[j]) { if (x[i].trim()) kept += x[i].length; p += x[i++].length; q += y[j++].length; }
    else if (j >= m || (i < n && t[(i + 1) * w + j] >= t[i * w + j + 1])) { mark(l, p, x[i].length); p += x[i++].length; }
    else { mark(r, q, y[j].length); q += y[j++].length; }
  }
  const size = Math.max(a.trim().length, b.trim().length);
  return size && kept / size < 0.3 ? null : { l, r };
}

// One line's coloured pieces cut at the marked ranges: [{text, color, italic, bold, mark}].
export function pieces(tokens, marks) {
  const out = [];
  let at = 0;
  for (const tok of tokens) {
    const end = at + tok.content.length;
    const cuts = [at, end];
    for (const [a, b] of marks || []) { if (a > at && a < end) cuts.push(a); if (b > at && b < end) cuts.push(b); }
    cuts.sort((p, q) => p - q);
    for (let k = 0; k + 1 < cuts.length; k++) {
      if (cuts[k] === cuts[k + 1]) continue;
      out.push({ text: tok.content.slice(cuts[k] - at, cuts[k + 1] - at), color: tok.color,
        italic: !!(tok.fontStyle & 1), bold: !!(tok.fontStyle & 2),
        mark: (marks || []).some(([a, b]) => cuts[k] >= a && cuts[k + 1] <= b) });
    }
    at = end;
  }
  return out;
}

// Where a thread asked on `line` (whose text was `was`) belongs now: the nearest line with that text, or 0.
export function moved(lines, line, was) {
  if (was === undefined || lines[line - 1] === was) return line <= lines.length ? line : 0;
  let best = 0;
  lines.forEach((text, i) => { if (text === was && (!best || Math.abs(i + 1 - line) < Math.abs(best - line))) best = i + 1; });
  return best;
}

// Where a line of a file went when the file was saved again: the same start and the same end keep their lines.
export function follows(was, now, line) {
  const least = Math.min(was.length, now.length);
  let a = 0, b = 0;
  while (a < least && was[a] === now[a]) a++;
  while (b < least - a && was[was.length - 1 - b] === now[now.length - 1 - b]) b++;
  if (line <= a) return line;
  if (line > was.length - b) return line + now.length - was.length;
  return Math.max(1, Math.min(line, now.length - b, now.length));
}
