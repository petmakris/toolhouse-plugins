// Builds ../static/shiki/: the Shiki highlighter (VS Code's grammars and its Dark+ theme) as offline ES modules.
// index.js holds the engine and the theme; each grammar is a chunk the page imports the first time a file needs it.
//   npm ci && npm run build
import { build } from "esbuild";
import { rmSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const out = join(here, "..", "static", "shiki");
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
      import theme from "@shikijs/themes/dark-plus";
      const LANGS = { ${LANGS.map((l) => `${JSON.stringify(l)}: () => import("@shikijs/langs/${l}")`).join(", ")} };
      const core = createHighlighterCore({ langs: [], themes: [theme], engine: createOnigurumaEngine(import("shiki/wasm")) });
      export async function tokens(code, lang) {
        if (!LANGS[lang]) return null;
        const h = await core;
        await h.loadLanguage(LANGS[lang]());
        return h.codeToTokensBase(code, { lang, theme: "dark-plus", tokenizeMaxLineLength: 5000 });
      }`,
  },
  bundle: true, format: "esm", splitting: true, minify: true, legalComments: "none",
  outdir: out, entryNames: "index", chunkNames: "[hash]",
  banner: { js: "/* Shiki 4.4.3 (MIT). Built by web_diff/build/build.mjs; do not edit. */" },
});
