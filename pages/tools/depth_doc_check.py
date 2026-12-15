#!/usr/bin/env -S uv run -q --script
# /// script
# requires-python = ">=3.10"
# dependencies = []
# ///
"""Ground a finished Zoomable before it is shown (skills/canvas, the `depth` manifest key). Offline apart from git.

Run:  uv run tools/depth_doc_check.py DOC.json --quotes SOURCE.txt [--quotes MORE.txt]

It checks what `webcompanion-canvas check` cannot: that the plates are true to their sources.
  - every `quote` block's text appears verbatim in a --quotes file (whitespace runs are one space, so a quote may
    wrap lines in the source; an ellipsis `...` in the quote splits it into parts that must each appear, in order);
  - `depth_code.py verify` passes: every baked code block is the file's own lines at its ref.
Exit 1 on any problem; prints the number of quotes and of parts on success.
"""
from __future__ import annotations

import argparse
import importlib.util
import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent


def _load_depth_code():
    spec = importlib.util.spec_from_file_location("depth_code", HERE / "depth_code.py")
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def squash(s: str) -> str:
    return re.sub(r"\s+", " ", s).strip()


def nodes(root: dict):
    """Every part, preorder."""
    stack = [root]
    while stack:
        n = stack.pop()
        yield n
        stack += reversed(n.get("children") or [])


def quote_in(text: str, sources: list[str]) -> bool:
    parts = [squash(p) for p in re.split(r"\.\.\.|…", text) if squash(p)]
    if not parts:  # an empty quote proves nothing
        return False
    for src in sources:
        pos = 0
        for part in parts:
            at = src.find(part, pos)
            if at < 0:
                break
            pos = at + len(part)
        else:
            return True
    return False


def check(doc: dict, quote_files: list[Path], dc=None) -> tuple[list[str], dict]:
    errs: list[str] = []
    root = (doc.get("depth") or {}).get("root")
    if not isinstance(root, dict):
        return ["no depth.root"], {}
    sources = []
    for p in quote_files:
        try:
            sources.append(squash(p.read_text(encoding="utf-8")))
        except (OSError, ValueError) as e:
            errs.append(f"--quotes {p}: cannot be read ({e.strerror if isinstance(e, OSError) else 'not UTF-8 text'})")
    parts = list(nodes(root))
    quotes = [(n.get("id"), b.get("text", "")) for n in parts for b in (n.get("plate") or {}).get("blocks") or [] if b.get("kind") == "quote"]
    errs += [f"{at}: quote not found verbatim in the sources: {text[:70]!r}" for at, text in quotes if not quote_in(text, sources)]
    try:
        errs += [p for p in (dc or _load_depth_code()).verify(doc) if not p.startswith("no code block carries")]
    except Exception as e:  # a git problem is a problem of the document too
        errs.append(f"depth_code verify: {e}")
    return errs, {"parts": len(parts), "quotes": len(quotes)}


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("doc")
    ap.add_argument("--quotes", action="append", default=[], help="a source file the quotes must appear in (repeatable)")
    a = ap.parse_args(argv)
    try:
        doc = json.loads(Path(a.doc).read_text())
    except (OSError, ValueError) as e:
        print(f"{a.doc}: {e}", file=sys.stderr)
        return 1
    errs, info = check(doc, [Path(q) for q in a.quotes])
    if errs:
        print("\n".join(errs), file=sys.stderr)
        return 1
    print(f"ok: {info['quotes']} quotes verbatim, {info['parts']} parts")
    return 0


if __name__ == "__main__":
    sys.exit(main())
