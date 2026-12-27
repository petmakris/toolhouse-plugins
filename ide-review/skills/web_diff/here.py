"""Prints where the reader of an open diff page is: the file, and the lines selected or lit, else the cursor's line."""
from __future__ import annotations

import argparse
import sys
import time

from webcompanion import api as wc

from skills.web_diff.push import split_lines


def here(sid: str) -> str:
    item = wc.get_item(sid, "__here__", allow_missing=True)
    if not item:
        raise ValueError("the page has not said where its reader is: it is not open, or was opened before this command existed")
    at = item["body"]
    side = "left" if at["side"] == "l" else "right"
    head = at["path"]
    if at["line"]:
        head += ":%d" % at["line"] + ("-%d" % at["last"] if at["last"] != at["line"] else "")
    unstaged = at.get("view") == "unstaged"
    head += " (%s side, %d s ago)" % ("new" if side == "right" else "staged" if unstaged else "old", max(0, time.time() - at["at"]))
    if not at["line"]:
        return head + "\nno line chosen"
    file = next((f for f in wc.get_item(sid, "__files__")["body"]["unstaged" if unstaged else "files"] if f["path"] == at["path"]), None)
    lines = split_lines(wc.get_item(sid, file["id"])["body"][side]) if file else []
    out = [head] + ["%d  %s" % (n, lines[n - 1]) for n in range(at["line"], min(at["last"], len(lines)) + 1)]
    if at["text"] and "\n" not in at["text"]:
        out.append("selected: " + at["text"])
    return "\n".join(out)


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(prog="web_diff.here", description=__doc__)
    ap.add_argument("--sid", required=True, help="the open page")
    res, rc = wc.run_cli("web_diff here", here, ap.parse_args(argv).sid, also=(ValueError,))
    if not rc:
        print(res)
    return rc


if __name__ == "__main__":
    sys.exit(main())
