// Tokens for the code blocks of a deck. stdin: JSON [{"lang": "java", "text": "..."}]; stdout: for each block its
// lines, each a list of [text, dark colour, light colour, font style]. Shiki (the highlighter of VS Code) colours them
// from the bundle the plugin already carries (annotate's static/shiki.min.js), so nothing is installed or fetched.
import { readFileSync } from "node:fs";

const STATIC = new URL("../../annotate/static/", import.meta.url);
const LIGHT = "light-plus";
// GitHub Dark, with Java's type names in the colour it gives types elsewhere: an editor's Java plugin colours them, the
// grammar alone leaves `String id` white. An annotation's @ takes the colour of its name.
const DARK = "github-dark-default", DECK_DARK = "deck-dark";
const JAVA = [
  { scope: ["storage.type.java", "storage.type.generic.java", "storage.type.object.array.java"], settings: { foreground: "#ffa657" } },
  { scope: ["punctuation.definition.annotation.java"], settings: { foreground: "#ff7b72" } },
];

globalThis.window = globalThis;
globalThis.ShikiBase = new URL("shiki-langs/", STATIC).href;
new Function(readFileSync(new URL("shiki.min.js", STATIC), "utf8"))();
const h = await globalThis.ShikiReady;
const github = h.getTheme(DARK);
await h.loadTheme({ ...github, name: DECK_DARK, settings: [...github.settings, ...JAVA] });

let input = "";
for await (const chunk of process.stdin) input += chunk;
const out = [];
for (const { lang, text } of JSON.parse(input)) {
  if (!(await globalThis.ShikiLangs.load(lang))) throw new Error(`no grammar for ${lang}`);
  const { tokens } = h.codeToTokens(text, { lang, themes: { dark: DECK_DARK, light: LIGHT }, defaultColor: false });
  out.push(tokens.map((line) => line.map((t) =>
    [t.content, t.htmlStyle["--shiki-dark"], t.htmlStyle["--shiki-light"], t.htmlStyle["--shiki-dark-font-style"] || ""])));
}
process.stdout.write(JSON.stringify(out));
