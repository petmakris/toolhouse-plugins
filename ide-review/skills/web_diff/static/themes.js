// The looks a reader can pick. `code` names Shiki's theme; the rest are solid colours, so contrast can be measured.
// `least` is the contrast every piece of code keeps against its line, changed lines included.
const dark = { scheme: "dark", least: 4.5, accent: "#4daafc", plus: "#9ccc65", minus: "#f48771", send: "#0e639c" };
const light = { scheme: "light", least: 4.5, accent: "#005fb8", plus: "#2e7d32", minus: "#c62828", send: "#005fb8" };

const black = { ...dark, least: 7, bg: "#000000", ink: "#f0f0f0", dim: "#a8a8a8", lift: "#1a1a1a", line: "#4a4a4a", add: "#04260b", addWord: "#094718", del: "#3a0709", delWord: "#6e0f15" };
// A black theme with colours of its own for each kind of word (words.js).
const own = (name, words, ink = black.ink) => ({ ...black, ink, name, code: name, words: { comment: "#8b949e", ...words } });

export const THEMES = {
  "dark-plus": { ...dark, name: "Dark+", code: "dark-plus", bg: "#1e1e1e", ink: "#d4d4d4", dim: "#9a9a9a", lift: "#2a2a2b", line: "#454545",
    add: "#373d29", addWord: "#55662f", del: "#4b1818", delWord: "#7a2424" },
  black: { ...black, name: "Black", code: "dark-plus" },
  "black-violet": own("Black Violet", { keyword: "#569cd6", control: "#c586c0", type: "#4ec9b0", method: "#d2a8ff", variable: "#9cdcfe", constant: "#79c0ff", string: "#ce9178", note: "#7fa8a0" }),
  "black-coral": own("Black Coral", { keyword: "#ff7b72", control: "#ff7b72", type: "#4ec9b0", method: "#d2a8ff", variable: "#9cdcfe", constant: "#79c0ff", string: "#a5d6a7", note: "#8b949e" }),
  "black-calm": own("Black Calm", { keyword: "#569cd6", control: "#c586c0", type: "#4ec9b0", method: "#ffffff", variable: "#9cdcfe", constant: "#b39ddb", string: "#ce9178", note: "#8b949e" }),
  "black-everforest": own("Black Everforest", { keyword: "#e67e80", control: "#e67e80", type: "#7fbbb3", method: "#a7c080", variable: "#d3c6aa", constant: "#d699b6", string: "#dbbc7f", note: "#9da9a0", comment: "#859289" }, "#d3c6aa"),
  "black-tokyo": own("Black Tokyo", { keyword: "#bb9af7", control: "#bb9af7", type: "#2ac3de", method: "#7aa2f7", variable: "#c0caf5", constant: "#ff9e64", string: "#9ece6a", note: "#7f88b0", comment: "#7f88b0" }, "#c0caf5"),
  "black-catppuccin": own("Black Catppuccin", { keyword: "#cba6f7", control: "#cba6f7", type: "#94e2d5", method: "#89b4fa", variable: "#cdd6f4", constant: "#fab387", string: "#a6e3a1", note: "#9399b2", comment: "#9399b2" }, "#cdd6f4"),
  "black-rose": own("Black Rosé", { keyword: "#5fa8c4", control: "#eb6f92", type: "#9ccfd8", method: "#ebbcba", variable: "#e0def4", constant: "#c4a7e7", string: "#e8a994", note: "#908caa", comment: "#908caa" }, "#e0def4"),
  "black-kanagawa": own("Black Kanagawa", { keyword: "#957fb8", control: "#e46876", type: "#7aa89f", method: "#7e9cd8", variable: "#dcd7ba", constant: "#d27e99", string: "#98bb6c", note: "#938aa9", comment: "#8a8980" }, "#dcd7ba"),
  "black-nord": own("Black Nord", { keyword: "#81a1c1", control: "#81a1c1", type: "#8fbcbb", method: "#88c0d0", variable: "#d8dee9", constant: "#b48ead", string: "#a3be8c", note: "#8a96ab", comment: "#8a96ab" }, "#e5e9f0"),
  contrast: { ...dark, name: "High contrast", least: 7, code: "github-dark-high-contrast", bg: "#0a0c10", ink: "#f0f3f6", dim: "#b3bac4", lift: "#1f242c", line: "#7a828e",
    accent: "#71b7ff", plus: "#4ae168", minus: "#ffb1af", add: "#08391c", addWord: "#0a5a28", del: "#4d1016", delWord: "#8c1d26" },
  "github-dark": { ...dark, name: "GitHub Dark", code: "github-dark-default", bg: "#0d1117", ink: "#e6edf3", dim: "#9aa4ae", lift: "#1c2129", line: "#3d444d",
    plus: "#3fb950", minus: "#f85149", add: "#12261e", addWord: "#1c5a2f", del: "#301b1f", delWord: "#7a2a2c" },
  monokai: { ...dark, name: "Monokai", code: "monokai", bg: "#272822", ink: "#f8f8f2", dim: "#a6a593", lift: "#33342c", line: "#55564b",
    accent: "#66d9ef", plus: "#a6e22e", minus: "#ff6a9b", add: "#364518", addWord: "#54701c", del: "#4f1f30", delWord: "#852a4c" },
  dracula: { ...dark, name: "Dracula", code: "dracula", bg: "#282a36", ink: "#f8f8f2", dim: "#a4abc8", lift: "#343746", line: "#565a72",
    accent: "#bd93f9", plus: "#50fa7b", minus: "#ff7b7b", add: "#214a3a", addWord: "#2b7450", del: "#532b3a", delWord: "#8a3a4a" },
  "tokyo-night": { ...dark, name: "Tokyo Night", code: "tokyo-night", bg: "#1a1b26", ink: "#a9b1d6", dim: "#868dab", lift: "#252734", line: "#424557",
    accent: "#7aa2f7", plus: "#73daca", minus: "#f7768e", send: "#5875b2", add: "#2c4147", addWord: "#3e6768", del: "#462d3b", delWord: "#723f50" },
  "one-dark-pro": { ...dark, name: "One Dark Pro", code: "one-dark-pro", bg: "#282c34", ink: "#b2b8c4", dim: "#9aa0ab", lift: "#333740", line: "#4f535c",
    accent: "#4aa5f0", plus: "#8cc265", minus: "#e8818a", send: "#377ab2", add: "#3c4a3e", addWord: "#506848", del: "#4d343d", delWord: "#723c46" },
  "catppuccin-mocha": { ...dark, name: "Catppuccin Mocha", code: "catppuccin-mocha", bg: "#1e1e2e", ink: "#cdd6f4", dim: "#8e94ad", lift: "#2c2d3e", line: "#4f5265",
    accent: "#89b4fa", plus: "#a6e3a1", minus: "#f38ba8", send: "#5a77a5", add: "#394545", addWord: "#546d5c", del: "#493446", delWord: "#734a5f" },
  "night-owl": { ...dark, name: "Night Owl", code: "night-owl", bg: "#011627", ink: "#d6deeb", dim: "#808d9c", lift: "#122637", line: "#3d4e5e",
    accent: "#82aaff", plus: "#22da6e", minus: "#ef5654", send: "#5874ad", add: "#083d35", addWord: "#0e6443", del: "#31222f", delWord: "#602e37" },
  "rose-pine": { ...dark, name: "Rosé Pine", code: "rose-pine", bg: "#191724", ink: "#e0def4", dim: "#8f8d9f", lift: "#292735", line: "#514f5e",
    accent: "#9ccfd8", plus: "#8fbf6f", minus: "#eb6f92", send: "#5a787d", add: "#313933", addWord: "#485a42", del: "#43293a", delWord: "#6d3a50" },
  "gruvbox-dark-hard": { ...dark, name: "Gruvbox Dark", code: "gruvbox-dark-hard", bg: "#1d2021", ink: "#ebdbb2", dim: "#9f967d", lift: "#2d2f2d", line: "#57544a",
    accent: "#6ea0a2", plus: "#9c9b23", minus: "#df7773", send: "#428083", add: "#363820", addWord: "#4e501e", del: "#402120", delWord: "#63221f" },
  "nord": { ...dark, name: "Nord", code: "nord", bg: "#2e3440", ink: "#d8dee9", dim: "#a9afba", lift: "#3c424e", line: "#5e646f",
    accent: "#98b2cc", plus: "#a3be8c", minus: "#d9a0a6", send: "#5f778f", add: "#45504f", addWord: "#5d6b5e", del: "#4b3d48", delWord: "#684651" },
  "kanagawa-wave": { ...dark, name: "Kanagawa", code: "kanagawa-wave", bg: "#1f1f28", ink: "#dcd7ba", dim: "#9a9687", lift: "#2e2e34", line: "#545351",
    accent: "#7e9cd8", plus: "#819d76", minus: "#d67d7f", send: "#5d73a0", add: "#303635", addWord: "#424e42", del: "#40262d", delWord: "#612c33" },
  "ayu-dark": { ...dark, name: "Ayu Dark", code: "ayu-dark", bg: "#10141c", ink: "#bfbdb6", dim: "#898987", lift: "#1e2228", line: "#414347",
    accent: "#4fbfff", plus: "#70bf56", minus: "#f06b73", send: "#337aa3", add: "#233628", addWord: "#365833", del: "#3d252d", delWord: "#6a373f" },
  "everforest-dark": { ...dark, name: "Everforest", code: "everforest-dark", bg: "#2d353b", ink: "#d3c6aa", dim: "#b4ab95", lift: "#3a4144", line: "#5b5e5a",
    accent: "#7fbbb3", plus: "#a7c080", minus: "#ea9394", send: "#547b76", add: "#455149", addWord: "#5e6d57", del: "#524449", delWord: "#775257" },
  "vesper": { ...dark, name: "Vesper", code: "vesper", bg: "#101010", ink: "#ffffff", dim: "#939393", lift: "#232323", line: "#535353",
    accent: "#6cb0ff", plus: "#8fbf6f", minus: "#f07070", send: "#4978ad", add: "#293323", addWord: "#435636", del: "#3d2323", delWord: "#6a3636" },
  "synthwave-84": { ...dark, name: "Synthwave ’84", code: "synthwave-84", bg: "#262335", ink: "#ffffff", dim: "#9f9ea6", lift: "#373545", line: "#63616e",
    accent: "#03edf9", plus: "#72f1b8", minus: "#fe757d", send: "#028086", add: "#354c4f", addWord: "#447569", del: "#512a3a", delWord: "#7c3040" },
  "light-plus": { ...light, name: "Light+", code: "light-plus", bg: "#ffffff", ink: "#1f1f1f", dim: "#616161", lift: "#f0f0f0", line: "#c8c8c8",
    add: "#e2f0cf", addWord: "#bfdd95", del: "#ffdcdc", delWord: "#ffb3b3" },
  "light-contrast": { ...light, name: "Light contrast", least: 7, code: "github-light-high-contrast", bg: "#ffffff", ink: "#0e1116", dim: "#4b535d", lift: "#e7ecf0", line: "#88929d",
    accent: "#0349b4", plus: "#055d20", minus: "#a0111f", send: "#0349b4", add: "#c9f7d3", addWord: "#86e89c", del: "#ffe0dc", delWord: "#ffb8b0" },
  "github-light-default": { ...light, name: "GitHub Light", code: "github-light-default", bg: "#ffffff", ink: "#1f2328", dim: "#686a6e", lift: "#ededee", line: "#c0c1c3",
    accent: "#0967d6", plus: "#116329", minus: "#cf222e", send: "#0969da", add: "#cfe0d4", addWord: "#9bbda5", del: "#f7dcde", delWord: "#efb4b8" },
  "catppuccin-latte": { ...light, name: "Catppuccin Latte", code: "catppuccin-latte", bg: "#eff1f5", ink: "#4c4f69", dim: "#60637b", lift: "#e2e4ea", line: "#c1c4ce",
    accent: "#1b5cdd", plus: "#2e731f", minus: "#ca0e37", send: "#1e66f5", add: "#cce1cd", addWord: "#a6cfa0", del: "#eacdd7", delWord: "#e5a4b5" },
  "ayu-light": { ...light, name: "Ayu Light", code: "ayu-light", bg: "#fcfcfc", ink: "#53575c", dim: "#6a6d72", lift: "#eeefef", line: "#cdcecf",
    accent: "#17719e", plus: "#43762a", minus: "#ad4d4e", send: "#1a7eb0", add: "#dff0d7", addWord: "#c0e2ae", del: "#fae5e5", delWord: "#f8cbcb" },
  "rose-pine-dawn": { ...light, name: "Rosé Pine Dawn", code: "rose-pine-dawn", bg: "#faf4ed", ink: "#524d72", dim: "#6a6584", lift: "#ede7e3", line: "#cbc5cb",
    accent: "#406e76", plus: "#2b762f", minus: "#975366", send: "#487c86", add: "#d1dcc8", addWord: "#a4c29e", del: "#efdddb", delWord: "#e2c3c6" },
  "gruvbox-light-hard": { ...light, name: "Gruvbox Light", code: "gruvbox-light-hard", bg: "#f9f5d7", ink: "#3c3836", dim: "#6a665d", lift: "#eae6ca", line: "#c4c0aa",
    accent: "#396d70", plus: "#6a6a12", minus: "#c4231c", send: "#428083", add: "#e6e2b1", addWord: "#d0ce88", del: "#f2d4b9", delWord: "#eaae98" },
  "solarized-light": { ...light, name: "Solarized Light", code: "solarized-light", bg: "#fdf6e3", ink: "#47565c", dim: "#5e6a6d", lift: "#eee9d8", line: "#cac9bd",
    accent: "#1e6ca4", plus: "#606e00", minus: "#c62d2a", send: "#217ab9", add: "#e5e3b6", addWord: "#cbcf84", del: "#f8d7c6", delWord: "#f2b3a6" },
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
