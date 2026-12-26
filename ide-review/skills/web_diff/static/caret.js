// Where the cursor goes. A spot is a line (from 1), a column (from 0), the column it wants to keep (`want`), and `from`: the
// other end of the selection, or null. No DOM here.
const WORD = /[\p{L}\p{N}_]/u;

export function move(lines, spot, key, { shift = false, word = false, edge = false, page = 20 } = {}) {
  const text = (n) => lines[n - 1] || "";
  const last = lines.length;
  let { line, col } = spot, want = null;
  const [a, b] = ends(spot);
  if ((key === "ArrowLeft" || key === "ArrowRight") && spot.from && !shift && !word && !edge) {
    ({ line, col } = key === "ArrowLeft" ? a : b);
  } else if (key === "ArrowLeft") {
    const indent = text(line).search(/\S|$/);
    if (edge) col = col === indent ? 0 : indent;
    else if (col === 0) { if (line > 1) col = text(--line).length; }
    else if (word) {
      while (col > 0 && !WORD.test(text(line)[col - 1])) col--;
      while (col > 0 && WORD.test(text(line)[col - 1])) col--;
    } else col--;
  } else if (key === "ArrowRight") {
    const end = text(line).length;
    if (edge) col = end;
    else if (col >= end) { if (line < last) { line++; col = 0; } }
    else if (word) {
      while (col < end && !WORD.test(text(line)[col])) col++;
      while (col < end && WORD.test(text(line)[col])) col++;
    } else col++;
  } else {
    const by = { ArrowUp: -1, ArrowDown: 1, PageUp: -page, PageDown: page }[key];
    want = spot.want ?? col;
    const to = edge ? (by < 0 ? 1 : last) : Math.min(last, Math.max(1, line + by));
    // Past the first or last line the cursor goes to its very start or end, as in an editor.
    col = edge || to === line ? (by < 0 ? 0 : text(to).length) : Math.min(want, text(to).length);
    line = to;
  }
  let from = shift ? spot.from || { line: spot.line, col: spot.col } : null;
  if (from && from.line === line && from.col === col) from = null;
  return { ...spot, line, col, want, from };
}

// The selection's two ends, first one first.
export function ends(spot) {
  const here = { line: spot.line, col: spot.col }, there = spot.from || here;
  return there.line < here.line || (there.line === here.line && there.col <= here.col) ? [there, here] : [here, there];
}

// What a copy takes: the selection, or the whole line when nothing is selected.
export function copied(lines, spot) {
  if (!spot.from) return lines[spot.line - 1] + "\n";
  const [a, b] = ends(spot);
  if (a.line === b.line) return lines[a.line - 1].slice(a.col, b.col);
  return [lines[a.line - 1].slice(a.col), ...lines.slice(a.line, b.line - 1), lines[b.line - 1].slice(0, b.col)].join("\n");
}
