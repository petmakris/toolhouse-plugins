// From two texts and git's changed ranges to the rows a page draws. No DOM here: tests run it under node.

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

// Runs of unchanged rows longer than they are worth become one fold: {from, to}, `to` excluded.
export function folds(rows, context = 4, least = 4) {
  const out = [];
  let i = 0;
  while (i < rows.length) {
    if (rows[i].t !== "same") { i++; continue; }
    let j = i;
    while (j < rows.length && rows[j].t === "same") j++;
    const from = i === 0 ? 0 : i + context, to = j === rows.length ? j : j - context;
    if (to - from >= least && !(i === 0 && j === rows.length)) out.push({ from, to });
    i = j;
  }
  return out;
}

// The first row of each run of changed rows.
export function changes(rows) {
  return rows.map((row, i) => (row.t !== "same" && (i === 0 || rows[i - 1].t === "same") ? i : -1)).filter((i) => i >= 0);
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
