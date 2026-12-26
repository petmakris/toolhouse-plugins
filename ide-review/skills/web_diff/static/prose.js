// A message of a conversation, from Markdown to nodes. Text nodes only: HTML in a message shows as its own text and never runs.
import { lexer } from "./marked.js";

// `Name`, `Name.java`, `dir/Name.java` or any of them with `:line` is a file of this diff when exactly one matches.
export function fileOf(text, paths) {
  const m = /^([\w@./-]{3,}?)(?::(\d+)(?:-\d+)?)?$/.exec(text);
  if (!m) return null;
  const hits = paths.flatMap((p, i) => {
    const base = p.slice(p.lastIndexOf("/") + 1);
    return p === m[1] || p.endsWith("/" + m[1]) || base.replace(/\.\w+$/, "") === m[1] ? [i] : [];
  });
  return hits.length === 1 ? { file: hits[0], line: m[2] ? +m[2] : 0 } : null;
}

// ```diff java: the marks leave the text, so the rest keeps its language's colours.
export function fence(info, text) {
  const [first = "", second = ""] = (info || "").trim().split(/\s+/);
  if (first !== "diff") return { lang: first, text, marks: [] };
  const lines = text.split("\n");
  const plain = lines.filter((l) => !/^(@@|---|\+\+\+)/.test(l));
  return { lang: second, text: plain.map((l) => l.replace(/^[-+ ]/, "")).join("\n"), marks: plain.map((l) => (l[0] === "+" ? "add" : l[0] === "-" ? "del" : "")) };
}

// `page` gives the page's own parts: el, paths, open(file, line), code(text, lang, marks), and choose(text), null when no answer is awaited.
export function prose(text, page) {
  const { el } = page;
  const inside = (tokens) => (tokens || []).flatMap(inline);
  function inline(t) {
    switch (t.type) {
      case "strong": return el("b", {}, ...inside(t.tokens));
      case "em": return el("em", {}, ...inside(t.tokens));
      case "del": return el("s", {}, ...inside(t.tokens));
      case "br": return el("br");
      case "checkbox": return el("i", { className: "tick" + (t.checked ? " on" : "") });
      case "codespan": {
        const to = fileOf(t.text, page.paths);
        return to ? el("button", { type: "button", className: "to", title: page.paths[to.file], onclick: () => page.open(to.file, to.line) }, el("code", { textContent: t.text }))
          : el("code", { textContent: t.text });
      }
      case "link": return /^(https?|mailto):/i.test(t.href) ? el("a", { href: t.href, target: "_blank", rel: "noopener" }, ...inside(t.tokens)) : inside(t.tokens);
      default: return t.tokens ? inside(t.tokens) : t.text ?? t.raw;
    }
  }
  const cells = (tag, row) => el("tr", {}, ...row.map((c) => { const e = el(tag, {}, ...inside(c.tokens)); if (c.align) e.style.textAlign = c.align; return e; }));
  function block(t) {
    switch (t.type) {
      case "space": case "def": return [];
      case "heading": return el("h" + Math.min(6, t.depth + 2), {}, ...inside(t.tokens));
      case "paragraph": return el("p", {}, ...inside(t.tokens));
      case "hr": return el("hr");
      case "blockquote": return el("blockquote", {}, ...t.tokens.flatMap(block));
      case "list": return el(t.ordered ? "ol" : "ul", t.ordered && t.start > 1 ? { start: t.start } : {}, ...t.items.map((i) => el("li", { className: i.task ? "task" : "" }, ...i.tokens.flatMap(block))));
      case "table": return el("div", { className: "table" }, el("table", {}, el("thead", {}, cells("th", t.header)), el("tbody", {}, ...t.rows.map((r) => cells("td", r)))));
      case "code": {
        if (t.lang === "choices") {
          if (!page.choose) return [];
          return el("div", { className: "choices" }, ...t.text.split("\n").map((c) => c.trim()).filter(Boolean).map((c) => el("button", { type: "button", textContent: c, onclick: () => page.choose(c) })));
        }
        const f = fence(t.lang, t.text);
        return page.code(f.text, f.lang, f.marks);
      }
      default: return inline(t);
    }
  }
  return lexer(text).flatMap(block);
}
