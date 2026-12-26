// Editing the right side: how changed ranges, colours and other people's changes follow what is typed. No DOM here.

// git's changed ranges after the right side's lines [at, at + removed) became `added` lines; `right` already holds them.
export function editHunks(hunks, left, right, at, removed, added) {
  const delta = added - removed, before = [], touched = [], after = [];
  for (const h of hunks) (h[2] + h[3] < at ? before : h[2] > at + removed ? after : touched).push(h);
  const off = (h) => (h ? h[2] + h[3] - h[0] - h[1] : 0);  // how far the right side is ahead of the left after a range
  const first = Math.min(at, ...touched.map((h) => h[2])), end = Math.max(at + removed, ...touched.map((h) => h[2] + h[3]));
  const offA = off(before[before.length - 1]), offB = touched.length ? off(touched[touched.length - 1]) : offA;
  let ls = first - offA, le = end - offB, rs = first, re = end + delta;
  while (ls < le && rs < re && left[ls - 1] === right[rs - 1]) { ls++; rs++; }
  while (ls < le && rs < re && left[le - 2] === right[re - 2]) { le--; re--; }
  const mine = le > ls || re > rs ? [[ls, le - ls, rs, re - rs]] : [];
  return [...before, ...mine, ...after.map(([a, b, c, d]) => [a, b, c + delta, d])];
}

// The changed ranges between two texts, in git's form, for when git was not asked.
export function lineDiff(a, b) {
  let p = 0, q = 0;
  while (p < a.length && p < b.length && a[p] === b[p]) p++;
  while (q < a.length - p && q < b.length - p && a[a.length - 1 - q] === b[b.length - 1 - q]) q++;
  const n = a.length - p - q, m = b.length - p - q;
  if (!n && !m) return [];
  if (!n || !m || n * m > 4e6) return [[p + 1, n, p + 1, m]];
  const w = m + 1, t = new Uint16Array((n + 1) * w);
  for (let i = n - 1; i >= 0; i--)
    for (let j = m - 1; j >= 0; j--)
      t[i * w + j] = a[p + i] === b[p + j] ? t[(i + 1) * w + j + 1] + 1 : Math.max(t[(i + 1) * w + j], t[i * w + j + 1]);
  const out = [];
  let i = 0, j = 0;
  while (i < n || j < m) {
    if (i < n && j < m && a[p + i] === b[p + j]) { i++; j++; continue; }
    const from = [i, j];
    while ((i < n || j < m) && !(i < n && j < m && a[p + i] === b[p + j]))
      if (j >= m || (i < n && t[(i + 1) * w + j] >= t[i * w + j + 1])) i++; else j++;
    out.push([p + from[0] + 1, i - from[0], p + from[1] + 1, j - from[1]]);
  }
  return out;
}

// Both texts' changes to `was` in one text, or null when they touch the same lines or lines side by side.
export function merge(was, mine, theirs) {
  const [w, m, t] = [was, mine, theirs].map((s) => s.split("\n"));
  const all = [...lineDiff(w, m).map((h) => [h, m]), ...lineDiff(w, t).map((h) => [h, t])].sort((x, y) => x[0][0] - y[0][0] || x[0][1] - y[0][1]);
  const out = [];
  let at = 1;
  for (let k = 0; k < all.length; k++) {
    const [[ls, lc, rs, rc], from] = all[k];
    if (k && all[k - 1][1] !== from && ls <= at) return null;
    out.push(...w.slice(at - 1, ls - 1), ...from.slice(rs - 1, rs - 1 + rc));
    at = ls + lc;
  }
  return [...out, ...w.slice(at - 1)].join("\n");
}

// A line's colours after an edit, until the highlighter has read it again: new text takes the colour before it.
export function carry(tokens, was, now) {
  if (!tokens || !tokens.length) return null;
  let p = 0, q = 0;
  while (p < was.length && p < now.length && was[p] === now[p]) p++;
  while (q < was.length - p && q < now.length - p && was[was.length - 1 - q] === now[now.length - 1 - q]) q++;
  const cut = (from, to) => {
    const out = [];
    let at = 0;
    for (const t of tokens) {
      const s = t.content.slice(Math.max(0, from - at), Math.max(0, to - at));
      if (s) out.push({ ...t, content: s });
      at += t.content.length;
    }
    return out;
  };
  const head = cut(0, p), typed = now.slice(p, now.length - q);
  return [...head, ...(typed ? [{ ...(head[head.length - 1] || tokens[0]), content: typed }] : []), ...cut(was.length - q, was.length)];
}

// One step of indentation as the file has it.
export function indentOf(lines) {
  if (lines.some((l) => l.startsWith("\t"))) return "\t";
  const least = Math.min(...lines.map((l) => /^ */.exec(l)[0].length).filter((n) => n > 1));
  return " ".repeat(least >= 2 && least <= 8 ? least : 4);
}

const HASH = "#", SLASH = "//";
const COMMENT = { java: SLASH, kotlin: SLASH, groovy: SLASH, scala: SLASH, typescript: SLASH, tsx: SLASH, javascript: SLASH, jsx: SLASH, vue: SLASH, go: SLASH, rust: SLASH,
  c: SLASH, cpp: SLASH, csharp: SLASH, swift: SLASH, php: SLASH, proto: SLASH, scss: SLASH, sql: "--", python: HASH, yaml: HASH, shellscript: HASH, properties: HASH,
  toml: HASH, docker: HASH, make: HASH, ruby: HASH, hcl: HASH, graphql: HASH };
// The lines as comments, or back when all of them are; null in a language with no line comment.
export function comment(lines, lang) {
  const c = COMMENT[lang], full = lines.filter((l) => l.trim());
  if (!c || !full.length) return null;
  if (full.every((l) => l.trimStart().startsWith(c))) return lines.map((l) => l.replace(new RegExp("^(\\s*)" + c + " ?"), "$1"));
  const at = Math.min(...full.map((l) => l.length - l.trimStart().length));
  return lines.map((l) => (l.trim() ? l.slice(0, at) + c + " " + l.slice(at) : l));
}
