// Copies ../static/marked.js (Markdown, for the conversations), builds ../static/code-theme.js (@petmakris/code-theme) and
// ../static/shiki/: the Shiki highlighter (VS Code's grammars, and the Shiki themes that ../static/themes.js names) as offline ES modules.
// index.js holds the engine; each grammar and theme is a chunk the page imports the first time it is needed.
//   npm ci && npm run build
import { build } from "esbuild";
import { readFileSync, rmSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const out = join(here, "..", "static", "shiki");

// The page's code colours and their lifting to 7:1 come from the package, never from a copy of its values.
const theme = JSON.parse(readFileSync(join(here, "node_modules/@petmakris/code-theme/package.json"), "utf8")).version;
await build({
  stdin: { resolveDir: here, loader: "js", contents: `export { CODE_THEME, CODE_GROUND, contrast, readable } from "@petmakris/code-theme";` },
  bundle: true, format: "esm", minify: false, legalComments: "none", external: ["shiki"],
  outfile: join(here, "..", "static", "code-theme.js"),
  banner: { js: `/* @petmakris/code-theme ${theme} (MIT), https://www.npmjs.com/package/@petmakris/code-theme. Built by web_diff/build/build.mjs; do not edit. */` },
});

const { THEMES } = await import("../static/themes.js");
const names = [...new Set(Object.values(THEMES).filter((t) => !t.words && !t.shiki).map((t) => t.code))];
const LANGS = ["java", "kotlin", "groovy", "scala", "typescript", "tsx", "javascript", "jsx", "vue", "python", "yaml",
  "json", "sql", "shellscript", "xml", "html", "css", "scss", "properties", "docker", "markdown", "go", "rust", "toml",
  "make", "c", "cpp", "csharp", "swift", "ruby", "php", "graphql", "proto", "hcl"];

rmSync(out, { recursive: true, force: true });
await build({
  stdin: {
    resolveDir: here,
    loader: "js",
    contents: `
      import { createHighlighterCore } from "shiki/core";
      import { createOnigurumaEngine } from "shiki/engine/oniguruma";
      const LANGS = { ${LANGS.map((l) => `${JSON.stringify(l)}: () => import("@shikijs/langs/${l}")`).join(", ")} };
      const THEMES = { ${names.map((t) => `${JSON.stringify(t)}: () => import("@shikijs/themes/${t}")`).join(", ")} };
      const core = createHighlighterCore({ langs: [], themes: [], engine: createOnigurumaEngine(import("shiki/wasm")) });
      export async function tokens(code, lang, theme) {
        if (!LANGS[lang]) return null;
        const h = await core;
        const own = typeof theme === "object";  // a theme of the page itself, from words.js
        await Promise.all([h.loadLanguage(LANGS[lang]()), h.loadTheme(own ? theme : THEMES[theme]())]);
        return h.codeToTokensBase(code, { lang, theme: own ? theme.name : theme, tokenizeMaxLineLength: 5000 });
      }`,
  },
  bundle: true, format: "esm", splitting: true, minify: true, legalComments: "none",
  outdir: out, entryNames: "index", chunkNames: "[hash]",
  banner: { js: "/* Shiki 4.4.3 (MIT). Built by web_diff/build/build.mjs; do not edit. */" },
});

const { version } = JSON.parse(readFileSync(join(here, "node_modules/marked/package.json"), "utf8"));
const lib = readFileSync(join(here, "node_modules/marked/lib/marked.esm.js"), "utf8").replace(/^\/\/# sourceMappingURL.*\n?/m, "");
writeFileSync(join(out, "..", "marked.js"), `/* marked ${version} (MIT), https://github.com/markedjs/marked. Copied by web_diff/build/build.mjs; do not edit. */\n${lib}`);
