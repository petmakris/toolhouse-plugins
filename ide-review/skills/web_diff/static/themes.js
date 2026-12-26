// The looks a reader can pick. `code` names Shiki's theme; the rest are solid colours, so contrast can be measured.
// `least` is the contrast every piece of code keeps against its line, changed lines included.
const dark = { scheme: "dark", least: 4.5, accent: "#4daafc", plus: "#9ccc65", minus: "#f48771", send: "#0e639c" };
const light = { scheme: "light", least: 4.5, accent: "#005fb8", plus: "#2e7d32", minus: "#c62828", send: "#005fb8" };

export const THEMES = {
  "dark-plus": { ...dark, name: "Dark+", code: "dark-plus", bg: "#1e1e1e", ink: "#d4d4d4", dim: "#9a9a9a", lift: "#2a2a2b", line: "#454545",
    add: "#373d29", addWord: "#55662f", del: "#4b1818", delWord: "#7a2424" },
  black: { ...dark, name: "Black", least: 7, code: "dark-plus", bg: "#000000", ink: "#f0f0f0", dim: "#a8a8a8", lift: "#1a1a1a", line: "#4a4a4a",
    add: "#06300f", addWord: "#0b5a1f", del: "#45090c", delWord: "#7d1218" },
  contrast: { ...dark, name: "High contrast", least: 7, code: "github-dark-high-contrast", bg: "#0a0c10", ink: "#f0f3f6", dim: "#b3bac4", lift: "#1f242c", line: "#7a828e",
    accent: "#71b7ff", plus: "#4ae168", minus: "#ffb1af", add: "#08391c", addWord: "#0a5a28", del: "#4d1016", delWord: "#8c1d26" },
  "github-dark": { ...dark, name: "GitHub Dark", code: "github-dark-default", bg: "#0d1117", ink: "#e6edf3", dim: "#9aa4ae", lift: "#1c2129", line: "#3d444d",
    plus: "#3fb950", minus: "#f85149", add: "#12261e", addWord: "#1c5a2f", del: "#301b1f", delWord: "#7a2a2c" },
  monokai: { ...dark, name: "Monokai", code: "monokai", bg: "#272822", ink: "#f8f8f2", dim: "#a6a593", lift: "#33342c", line: "#55564b",
    accent: "#66d9ef", plus: "#a6e22e", minus: "#ff6a9b", add: "#364518", addWord: "#54701c", del: "#4f1f30", delWord: "#852a4c" },
  dracula: { ...dark, name: "Dracula", code: "dracula", bg: "#282a36", ink: "#f8f8f2", dim: "#a4abc8", lift: "#343746", line: "#565a72",
    accent: "#bd93f9", plus: "#50fa7b", minus: "#ff7b7b", add: "#214a3a", addWord: "#2b7450", del: "#532b3a", delWord: "#8a3a4a" },
  "light-plus": { ...light, name: "Light+", code: "light-plus", bg: "#ffffff", ink: "#1f1f1f", dim: "#616161", lift: "#f0f0f0", line: "#c8c8c8",
    add: "#e2f0cf", addWord: "#bfdd95", del: "#ffdcdc", delWord: "#ffb3b3" },
  "light-contrast": { ...light, name: "Light contrast", least: 7, code: "github-light-high-contrast", bg: "#ffffff", ink: "#0e1116", dim: "#4b535d", lift: "#e7ecf0", line: "#88929d",
    accent: "#0349b4", plus: "#055d20", minus: "#a0111f", send: "#0349b4", add: "#c9f7d3", addWord: "#86e89c", del: "#ffe0dc", delWord: "#ffb8b0" },
};

const rgb = (hex) => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16));
const light1 = (c) => { c /= 255; return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4; };
const lum = (hex) => { const [r, g, b] = rgb(hex).map(light1); return 0.2126 * r + 0.7152 * g + 0.0722 * b; };
export function contrast(a, b) {
  const [x, y] = [lum(a), lum(b)].sort((p, q) => q - p);
  return (x + 0.05) / (y + 0.05);
}

// `colour`, moved towards white (or black on a light theme) until it reads on every line of the theme, or on its marked words.
export function readable(colour, theme, marked = false) {
  const grounds = marked ? [theme.addWord, theme.delWord] : [theme.bg, theme.add, theme.del];
  const from = /^#[0-9a-f]{6}/i.test(colour || "") ? colour.slice(0, 7) : theme.ink;
  const end = theme.scheme === "dark" ? 255 : 0;
  for (let k = 0; ; k += 0.05) {
    const c = "#" + rgb(from).map((v) => Math.round(v + (end - v) * Math.min(k, 1)).toString(16).padStart(2, "0")).join("");
    if (k >= 1 || grounds.every((b) => contrast(c, b) >= theme.least)) return c;
  }
}
