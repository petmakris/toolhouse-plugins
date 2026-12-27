"""Shows the reader of an open diff page a place in it: the page goes to the lines and lights them."""
from __future__ import annotations

import argparse
import re
import sys
import time
from urllib.parse import unquote, urlsplit

from webcompanion import api as wc

from skills.web_diff.push import KIND, split_lines

PLACE = re.compile(r"(.+?):(\d+)(?:-(\d+))?")
ADDRESS_PATH = re.compile(r"/s/([^/]+)/?")


def from_address(text: str):
    """The sid and the place of a page address, `https://<host>/s/<sid>/#Name.java:12-20`; None for anything else."""
    if not re.match(r"https?://", text):
        return None
    url = urlsplit(text)
    m = ADDRESS_PATH.fullmatch(url.path)
    place = unquote(url.fragment).rstrip("~")
    return (m[1], place) if m and place else None


def point(sid: str, place: str, left: bool = False) -> str:
    """Moves the page of `sid` to `place`; returns the lines it lights, so a wrong number is seen at once."""
    m = PLACE.fullmatch(place)
    if not m:
        raise ValueError("a place is Name.java:42 or Name.java:42-50, not " + place)
    name, line, last = m[1], int(m[2]), int(m[3] or m[2])
    files = wc.get_item(sid, "__files__")["body"]["files"]
    found = [f for f in files if f["path"] == name] or [f for f in files if f["path"].endswith("/" + name)]
    if len(found) != 1:
        raise ValueError("%s: %s" % (name, "more than one file: " + ", ".join(f["path"] for f in found) if found else "not a file of this diff"))
    side = "left" if left or found[0]["status"] == "D" else "right"
    lines = split_lines(wc.get_item(sid, found[0]["id"])["body"][side])
    if not 1 <= line <= last <= len(lines):
        raise ValueError("%s has lines 1 to %d on the %s" % (name, len(lines), side))
    wc.put_items(sid, {"__point__": {"path": found[0]["path"], "side": side[0], "line": line, "last": last, "at": time.time()}}, kind=KIND)
    return "\n".join("%d  %s" % (n, lines[n - 1]) for n in range(line, last + 1))


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(prog="web_diff.point", description=__doc__)
    ap.add_argument("place", help="Name.java:42, Name.java:42-50 for a block, or a page address with a place: https://<host>/s/<sid>/#Name.java:42-50")
    ap.add_argument("--sid", help="the open page; not needed with a page address")
    ap.add_argument("--left", action="store_true", help="the old side")
    a = ap.parse_args(argv)
    linked = from_address(a.place)
    if linked:
        a.sid, a.place = linked
    elif not a.sid:
        ap.error("give --sid, or a page address with a place")
    res, rc = wc.run_cli("web_diff point", point, a.sid, a.place, a.left, also=(ValueError,))
    if not rc:
        print(res)
    return rc


if __name__ == "__main__":
    sys.exit(main())
