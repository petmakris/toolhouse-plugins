// Tokens for the code blocks of a deck. stdin: JSON [{"lang": "java", "text": "..."}]; stdout: for each block its
// lines, each a list of [text, colour, font style]. Shiki (the highlighter of VS Code) colours them from the bundle the
// plugin already carries (annotate's static/shiki.min.js), so nothing is installed or fetched. The theme is
// @petmakris/backdrop's code theme (annotate's static/backdrop/code-theme.json, its version in VERSION there):
// VS Code's Dark+ on black, each colour lifted until it reads at 7:1. All code in a deck is dark.
import { readFileSync } from "node:fs";

const STATIC = new URL("../../annotate/static/", import.meta.url);
const THEME = JSON.parse(readFileSync(new URL("backdrop/code-theme.json", STATIC), "utf8"));
// An annotation (`@Column`, its @ too) takes the colour of a function name, as the house rule and the diff page have it;
// Dark+'s grammar alone colours the name as a type and leaves the @ plain.
const scopes = (rule) => [].concat(rule.scope || []);
const FUNCTION = THEME.tokenColors.find((r) => scopes(r).includes("entity.name.function")).settings.foreground;
const DECK = "deck-code";
const ANNOTATION = { scope: ["storage.type.annotation.java", "punctuation.definition.annotation.java"],
                     settings: { foreground: FUNCTION } };

globalThis.window = globalThis;
globalThis.ShikiBase = new URL("shiki-langs/", STATIC).href;
new Function(readFileSync(new URL("shiki.min.js", STATIC), "utf8"))();
const h = await globalThis.ShikiReady;
await h.loadTheme({ ...THEME, name: DECK, settings: undefined, tokenColors: [...THEME.tokenColors, ANNOTATION] });

let input = "";
for await (const chunk of process.stdin) input += chunk;
const out = [];
for (const { lang, text } of JSON.parse(input)) {
  if (!(await globalThis.ShikiLangs.load(lang))) throw new Error(`no grammar for ${lang}`);
  const { tokens } = h.codeToTokens(text, { lang, theme: DECK });
  const italic = (t) => (t.fontStyle & 1 ? "italic" : "");
  out.push(tokens.map((line) => line.map((t) => [t.content, t.color || THEME.fg, italic(t)])));
}
process.stdout.write(JSON.stringify(out));
