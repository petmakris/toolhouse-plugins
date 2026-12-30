#!/usr/bin/env python3
"""The one reader of a deck's steps and captions.

    pages-run slides.reader DECK.html [--from N] [--json]    the words a narration says, step by step
    python3 reader.py DECK.html --steps                      every step: caption, what it adds, what it removes

`bin/deck-text`, the old `bin/deck-steps` page and `talk:talk` (narrating a deck) read a deck through this module, so they count
steps as `framework/deck.js` does:

- a slide is an element with class `slide`, numbered from 1 in document order;
- a reveal is an element with class `frag`; its step is the rank, from 1, of its `data-frag` number among the slide's
  distinct numbers (a `frag` with no number is a number of its own, after all numbered ones, in document order);
- step 0 is the slide as it opens; the last step is `total`: the number of distinct reveals, plus one, the whole slide,
  when the slide sits under `.focus` or holds a `.focus` or `[data-dim]` element (and has any reveal at all);
- `data-out="n"` takes an element away at the first step whose `data-frag` number is `n` or more.

A caption (framework/deck.css, references/components.md, "Captions") is `class="say say0"` for step 0 and
`class="say frag" data-frag="k"` for step k. Its words are the text of the `data-edit` elements inside it, else its
whole text.

Where the words of a narration come from, per slide:
- A slide with captions says its captions.
- A slide with none says its title at step 0, then at each step what the step adds: the first heading inside a reveal
  (`b`, `strong`, `h1` to `h3`, a window bar) or, with none, its words, cut at the end of the first sentence and at
  MAX_WORDS. A step that adds no words is silent: the deck passes over it with the next step that speaks.
Standard library only.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from html.parser import HTMLParser
from pathlib import Path

MAX_WORDS = 24
VOID = {"area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr"}
INLINE = {"a", "abbr", "b", "code", "em", "i", "kbd", "mark", "small", "strong", "sub", "sup", "u"}   # no space at their edge
SKIP = {"script", "style", "title", "defs", "marker", "head", "noscript"}
CHROME = {"num", "pg", "floatnav", "step-ctl", "sr-rail", "present-bar"}   # numbers and the deck's own controls
HEADINGS = ("b", "strong", "h1", "h2", "h3")
TITLE_CLASSES = {"title", "ctitle", "dname"}   # deck.js (its steps panel too) looks for the title in these


class ReadError(ValueError):
    """The deck cannot be read or narrated: no slide, or nothing to say."""


class Node:
    __slots__ = ("tag", "attrs", "kids", "parent")

    def __init__(self, tag: str, attrs: dict, parent: "Node | None"):
        self.tag, self.attrs, self.kids, self.parent = tag, attrs, [], parent

    def classes(self) -> set:
        return set((self.attrs.get("class") or "").split())

    def walk(self):
        yield self
        for kid in self.kids:
            if isinstance(kid, Node):
                yield from kid.walk()

    def ancestors(self):
        n = self.parent
        while n is not None:
            yield n
            n = n.parent


class Builder(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.root = Node("#root", {}, None)
        self.stack = [self.root]

    def handle_starttag(self, tag, attrs):
        node = Node(tag, {k: (v or "") for k, v in attrs}, self.stack[-1])
        self.stack[-1].kids.append(node)
        if tag not in VOID:
            self.stack.append(node)

    def handle_startendtag(self, tag, attrs):
        self.stack[-1].kids.append(Node(tag, {k: (v or "") for k, v in attrs}, self.stack[-1]))

    def handle_endtag(self, tag):
        if tag in [n.tag for n in self.stack[1:]]:
            while self.stack[-1].tag != tag:
                self.stack.pop()
            self.stack.pop()

    def handle_data(self, data):
        self.stack[-1].kids.append(data)


def parse(html: str) -> Node:
    builder = Builder()
    builder.feed(html)
    builder.close()
    return builder.root


def text_of(node: Node) -> str:
    """The words under a node: every element's edge is a space except the inline text tags (INLINE), so a code word
    inside a sentence stays in it and two chips side by side stay two words."""
    out: list[str] = []

    def go(n: Node) -> None:
        if n.tag in SKIP or n.classes() & CHROME:
            return
        block = n.tag not in INLINE and n.tag not in ("#text",)
        if block:
            out.append(" ")
        for kid in n.kids:
            go(kid) if isinstance(kid, Node) else out.append(kid)
        if block:
            out.append(" ")

    go(node)
    return re.sub(r"\s+", " ", "".join(out)).strip()


def caption_words(node: Node) -> str:
    """The words of a caption element: its `data-edit` elements (the outermost ones), else the element whole."""
    edits = [n for n in node.walk() if "data-edit" in n.attrs]
    outer = [n for n in edits if not any(a in edits for a in n.ancestors())]
    return " ".join(t for t in (text_of(n) for n in outer) if t) if outer else text_of(node)


def sentence(text: str) -> str:
    """Ends in a full stop, so a reader splits the words into sentences where a caption ends."""
    text = text.strip()
    return text if not text or text[-1] in ".!?…:" else text + "."


def cut(text: str) -> str:
    """The first sentence of `text`, at most MAX_WORDS words."""
    first = re.split(r"(?<=[.!?])\s+", text.strip(), maxsplit=1)[0]
    return " ".join(first.split()[:MAX_WORDS])


def heading_of(node: Node) -> str:
    for n in node.walk():
        if n.tag in HEADINGS or "bar" in n.classes():
            t = text_of(n)
            if t:
                return t
    return ""


def title_node(slide: Node) -> "Node | None":
    return next((n for n in slide.walk() if n is not slide and (n.tag in ("h1", "h2") or n.classes() & TITLE_CLASSES)
                 and text_of(n)), None)


def _number(raw: str, k: int) -> float:
    try:
        return float(raw) if raw != "" else 1e6 + k
    except ValueError:
        return 1e6 + k


def _slide(sl: Node, n: int) -> dict:
    frags = [x for x in sl.walk() if x is not sl and "frag" in x.classes()]
    keyed = [_number(f.attrs.get("data-frag", ""), k) if "data-frag" in f.attrs else 1e6 + k for k, f in enumerate(frags)]
    keys = sorted(set(keyed))
    step_of = {id(f): keys.index(key) + 1 for f, key in zip(frags, keyed)}
    fades = any("focus" in a.classes() for a in [sl, *sl.ancestors()]) or any(
        "focus" in x.classes() or "data-dim" in x.attrs for x in sl.walk() if x is not sl)
    total = len(keys) + (1 if fades and keys else 0) if keys else 0

    def out_step(raw: str) -> "int | None":
        try:
            v = float(raw)
        except ValueError:
            return None
        return next((r + 1 for r, key in enumerate(keys) if key >= v), None)

    tnode = title_node(sl)
    captions: dict[int, list[str]] = {}
    groups: list[list] = []   # [element, show step, out step, words]

    def go(node: Node, show: int, out: "int | None") -> None:
        if node.tag in SKIP or node.classes() & CHROME:
            return
        cls = node.classes()
        if "say0" in cls or ("say" in cls and id(node) in step_of):
            captions.setdefault(0 if "say0" in cls else step_of[id(node)], []).append(caption_words(node))
            return
        if node is tnode:
            return
        if id(node) in step_of:
            show = max(show, step_of[id(node)])
        if node.attrs.get("data-out", "") != "":
            o = out_step(node.attrs["data-out"])
            if o is not None:
                out = o if out is None else min(out, o)
        for kid in node.kids:
            if isinstance(kid, Node):
                go(kid, show, out)
                continue
            t = re.sub(r"\s+", " ", kid).strip()
            if not t:
                continue
            if groups and groups[-1][0] is node:
                groups[-1][3] += " " + t
            else:
                groups.append([node, show, out, t])

    for kid in sl.kids:
        if isinstance(kid, Node):
            go(kid, 0, None)
    heads: dict[int, list[str]] = {}
    for f in frags:
        k = step_of[id(f)]
        if "say" in f.classes() or any("say" in a.classes() for a in f.ancestors()):
            continue
        h = heading_of(f) or text_of(f)
        if h:
            heads.setdefault(k, []).append(h)
    steps = []
    for k in range(total + 1):
        steps.append({
            "step": k,
            "caption": " ".join(t for t in captions.get(k, []) if t),
            "adds": [g[3] for g in groups if g[1] == k],
            "removes": [g[3] for g in groups if g[2] == k],
            "heads": heads.get(k, []),
        })
    title = text_of(tnode) if tnode else ""
    return {"n": n, "id": sl.attrs.get("id") or None, "title": title or f"Slide {n}", "titled": bool(title),
            "total": total, "captioned": any(s["caption"] for s in steps), "steps": steps}


def read(html: str) -> dict:
    """{"title", "slides": [{n, id, title, titled, total, captioned, steps: [{step, caption, adds, removes, heads}]}]}"""
    root = parse(html)
    slides = [n for n in root.walk() if "slide" in n.classes()]
    if not slides:
        raise ReadError("no slide in the deck: a slide is an element with class slide")
    t = next((n for n in root.walk() if n.tag == "title"), None)
    return {"title": text_of(t) if t else "", "slides": [_slide(sl, k) for k, sl in enumerate(slides, 1)]}


def says(slide: dict) -> list[dict]:
    """What a narration says on one slide: [{step, text}], the captions or, with none, the title and what steps add."""
    out = []
    if slide["captioned"]:
        return [{"step": s["step"], "text": sentence(s["caption"])} for s in slide["steps"] if s["caption"]]
    if slide["titled"]:
        out.append({"step": 0, "text": sentence(slide["title"])})
    for s in slide["steps"][1:]:
        text = " ".join(sentence(cut(h)) for h in s["heads"]) or " ".join(sentence(cut(a)) for a in s["adds"][:1])
        if text:
            out.append({"step": s["step"], "text": text})
    return out


def narration(deck: dict, start: int = 1) -> list[dict]:
    """The steps a narration says from slide `start` on, in deck order: {slide, step, text}. A player puts the deck at
    `slide` and `step` (framework/deck.js, the step API: message deck:go) when it begins to say `text`."""
    slides = deck["slides"]
    if not 1 <= start <= len(slides):
        raise ReadError(f"the deck has {len(slides)} slides: there is no slide {start}")
    items = [{"slide": sl["n"], "step": s["step"], "text": s["text"]} for sl in slides[start - 1:] for s in says(sl)]
    if not items:
        raise ReadError(f"nothing to say from slide {start} on: no caption, and no title or words at any step")
    return items


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("deck", type=Path)
    ap.add_argument("--from", dest="start", type=int, default=1, metavar="N", help="start at slide N")
    ap.add_argument("--json", action="store_true", help="print JSON")
    ap.add_argument("--steps", action="store_true", help="every step of every slide, not the narration")
    a = ap.parse_args(argv)
    deck = a.deck / f"{a.deck.name}.html" if a.deck.is_dir() else a.deck
    if not deck.is_file():
        print(f"reader: no deck at {deck}", file=sys.stderr)
        return 2
    try:
        data = read(deck.read_text())
        if a.steps:
            print(json.dumps(data, ensure_ascii=False, indent=1))
            return 0
        items = narration(data, a.start)
    except ReadError as err:
        print(f"reader: {err}", file=sys.stderr)
        return 2
    if a.json:
        print(json.dumps({"title": data["title"], "slides": len(data["slides"]), "start": a.start, "items": items},
                         ensure_ascii=False))
    else:
        for item in items:
            print(f"{item['slide']}.{item['step']}  {item['text']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
