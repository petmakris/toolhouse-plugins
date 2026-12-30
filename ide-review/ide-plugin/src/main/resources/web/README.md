# Bundled web assets

`highlight.min.js` — Highlight.js v11.11.1 "common" build, fetched from
cdnjs, BSD-3-Clause (the licence banner is retained at the top of the file).
Registers 36 languages including java, kotlin, python, yaml, json, xml,
bash, sql, typescript and diff.

Bundled rather than loaded from a CDN so the synthesis popup highlights code
with no network access. Read by `SynthesisAssets` and inlined into the JCEF
document by `SynthesisHtmlRenderer.toDocument`.

To upgrade: replace the file, then re-run `SynthesisAssetsTest`.

`code-theme/` — a vendored copy of `@petmakris/code-theme` (`code.css`, version in `VERSION`: 0.1.0). Its `--code-*`
variables colour every code block and inline code chip of the synthesis popup, and `hljs-map.css` binds highlight.js's
token classes to them: the only place a token class gets a colour. `SynthesisAssets.codeVar(name)` reads a variable's
value for the Swing fallback, whose CSS has no variables. To upgrade: replace `code.css` and `VERSION` from the new
package's `dist/`, then re-run `SynthesisAssetsTest`.
