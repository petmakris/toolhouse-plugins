// The looks a reader can pick. Code is on @petmakris/code-theme's black in its Dark+ colours (code-theme.js, built from the package):
// `shiki` is that Shiki theme and `code` its name. The rest are solid colours, so contrast can be measured.
import { CODE_GROUND, CODE_THEME, contrast, readable as lift } from "./code-theme.js";

const black = { scheme: "dark", bg: CODE_GROUND, ink: "#f0f0f0", dim: "#a8a8a8", lift: "#1a1a1a", line: "#4a4a4a", accent: "#4daafc", plus: "#9ccc65", minus: "#f48771", send: "#0e639c",
  add: "#0a3a16", addWord: "#0f5824", del: "#521014", delWord: "#86202a" };

// A theme with `words`, a colour for each kind of word (words.js), needs no `code`'s own colours; `code` is then only its name.
export const THEMES = {
  black: { ...black, name: "Black", code: CODE_THEME.name, shiki: CODE_THEME },
};

export { contrast };

// `colour` as the theme has it when it reads on that ground (bg, add, del, addWord, delWord); else code-theme lifts it until it reads
// at 7:1 there. A token with no colour of its own is the theme's ink.
export function readable(colour, theme, ground = "bg") {
  return lift(/^#[0-9a-f]{6}/i.test(colour || "") ? colour.slice(0, 7) : theme.ink, theme[ground]);
}
