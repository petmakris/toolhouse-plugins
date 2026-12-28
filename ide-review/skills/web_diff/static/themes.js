// The looks a reader can pick. `code` names Shiki's theme; the rest are solid colours, so contrast can be measured.
// `least` is the contrast every piece of code keeps against its line, changed lines included.
const black = { scheme: "dark", least: 7, bg: "#000000", ink: "#f0f0f0", dim: "#a8a8a8", lift: "#1a1a1a", line: "#4a4a4a", accent: "#4daafc", plus: "#9ccc65", minus: "#f48771", send: "#0e639c",
  add: "#0a3a16", addWord: "#0f5824", del: "#521014", delWord: "#86202a" };

// A theme with `words`, a colour for each kind of word (words.js), needs no `code`'s own colours; `code` is then only its name.
export const THEMES = {
  black: { ...black, name: "Black", code: "dark-plus" },
};

const rgb = (hex) => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16));
const light1 = (c) => { c /= 255; return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4; };
const lum = (hex) => { const [r, g, b] = rgb(hex).map(light1); return 0.2126 * r + 0.7152 * g + 0.0722 * b; };
export function contrast(a, b) {
  const [x, y] = [lum(a), lum(b)].sort((p, q) => q - p);
  return (x + 0.05) / (y + 0.05);
}

// `colour` as the theme has it when it reads on that ground (bg, add, del, addWord, delWord); else every channel moves the same
// way until it does. Its own strength stays, where mixing in white would wash it out.
export function readable(colour, theme, ground = "bg") {
  const from = rgb(/^#[0-9a-f]{6}/i.test(colour || "") ? colour : theme.ink);
  const by = theme.scheme === "dark" ? 4 : -4;
  for (let d = 0; ; d += by) {
    const c = "#" + from.map((v) => Math.min(255, Math.max(0, v + d)).toString(16).padStart(2, "0")).join("");
    if (Math.abs(d) >= 256 || contrast(c, theme[ground]) >= theme.least) return c;
  }
}
