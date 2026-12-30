// A code theme from one colour for each kind of word. No DOM here.
const KINDS = {
  comment: ["comment", "punctuation.definition.comment"],
  string: ["string", "punctuation.definition.string", "markup.inline.raw", "constant.character"],
  constant: ["constant.numeric", "constant.language", "constant.other", "variable.other.constant", "variable.other.enummember", "support.constant"],
  keyword: ["keyword", "storage", "variable.language", "entity.name.tag", "storage.type.primitive", "keyword.operator.new", "keyword.operator.expression", "punctuation.definition.heading", "markup.heading"],
  control: ["keyword.control"],
  type: ["entity.name.type", "entity.name.class", "entity.name.namespace", "entity.other.inherited-class", "support.type", "support.class", "storage.type.java", "storage.type.generic", "storage.type.object",
    "storage.type.groovy", "storage.type.annotation.kotlin"],
  method: ["entity.name.function", "support.function"],
  variable: ["variable", "entity.other.attribute-name", "support.type.property-name", "meta.object-literal.key"],
  note: ["storage.type.annotation", "punctuation.definition.annotation", "meta.decorator punctuation.decorator", "entity.name.function.decorator"],
  ink: ["keyword.operator", "punctuation", "storage.modifier.package", "storage.modifier.import", "storage.type.function.arrow", "meta.template.expression"],
};
const made = new Map();
export function codeTheme(t) {
  if (!t.words) return t.shiki || t.code;
  if (!made.has(t.code)) made.set(t.code, {
    name: t.code, type: t.scheme, colors: { "editor.background": t.bg, "editor.foreground": t.ink },
    tokenColors: Object.entries(KINDS).map(([kind, scope]) => ({ scope, settings: { foreground: t.words[kind] || t.ink } })),
  });
  return made.get(t.code);
}

// A grammar calls `Config` in `Config.of(1)` a variable and `new Config(1)` a method. By its case, a word is a class or a constant.
const CASED = new Set(["java", "kotlin", "scala", "groovy", "csharp", "typescript", "tsx", "vue"]);
const WORD = /[A-Za-z_$][\w$]*/g;
export function named(lines, t, lang) {
  if (!t.words || !lines || !CASED.has(lang)) return lines;
  const plain = new Set([t.ink, t.words.variable, t.words.method].map((c) => c.toLowerCase()));
  const kind = (w) => (/^[A-Z][A-Z0-9_$]+$/.test(w) ? "constant" : /^[A-Z].*[a-z]/.test(w) ? "type" : null);
  return lines.map((line) => line.flatMap((tok) => {
    if (!plain.has((tok.color || "").toLowerCase())) return [tok];
    const out = [];
    let at = 0;
    for (const m of tok.content.matchAll(WORD)) {
      const k = kind(m[0]);
      if (!k) continue;
      if (m.index > at) out.push({ ...tok, content: tok.content.slice(at, m.index) });
      out.push({ ...tok, content: m[0], color: t.words[k] });
      at = m.index + m[0].length;
    }
    if (at < tok.content.length) out.push({ ...tok, content: tok.content.slice(at) });
    return out;
  }));
}
