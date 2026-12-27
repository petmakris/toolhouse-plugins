"""Follows a link webdiff://<session>/<Name.java>:42-50: the open diff page goes to the place, and no window moves.

Runs from the app that install.sh makes, with the Mac's own Python. When no page in sight answers, the page opens in the browser.
"""
import json
import re
import subprocess
import sys
import time
import urllib.parse
import urllib.request
from pathlib import Path

LINK = re.compile(r"webdiff://([0-9a-f-]{8,64})/([\w./$ -]+?)(?::(\d{1,7})(?:-(\d{1,7}))?)?~?")
CONFIG = Path.home() / ".claude" / "webcompanion" / "config.json"


def parse(link):
    m = LINK.fullmatch(urllib.parse.unquote(link))
    return m and (m[1], m[2], int(m[3] or 1), int(m[4] or m[3] or 1))


def find(files, name):
    found = [f for f in files if f["path"] == name] or [f for f in files if f["path"].endswith("/" + name)]
    return found[0] if found else None


def page(conf, sid, name, line, last):
    """The address the browser is used to: the public name when there is one, else this computer's port."""
    public = [h for h in conf.get("allowed_hosts") or [] if h.count(".") > 1]
    base = "https://" + public[0] if public else "http://127.0.0.1:%d" % conf.get("port", 3080)
    return "%s/s/%s/#%s:%d-%d" % (base, sid, urllib.parse.quote(name), line, last)


def main(link):
    got = parse(link)
    if not got:
        return 2
    sid, name, line, last = got
    try:
        conf = json.loads(CONFIG.read_text())
    except (OSError, ValueError):
        conf = {}

    def ask(anchor, body=None):
        head = {"Content-Type": "application/json"}
        if conf.get("token"):
            head["Authorization"] = "Bearer " + conf["token"]
        r = urllib.request.Request("http://127.0.0.1:%d/s/%s/items/%s" % (conf.get("port", 3080), sid, anchor), headers=head,
                                   data=None if body is None else json.dumps(body).encode(), method="GET" if body is None else "PUT")
        with urllib.request.urlopen(r, timeout=5) as a:
            return json.loads(a.read() or b"{}")

    file = find(ask("__files__")["body"]["files"], name)
    if not file:
        return 1
    now = time.time()
    ask("__point__", {"path": file["path"], "side": "l" if file["status"] == "D" else "r", "line": line, "last": last, "at": now})
    # A page that is on screen says where its reader is as soon as it has moved.
    while time.time() < now + 2.5:
        time.sleep(0.1)
        try:
            here = ask("__here__")["body"]
        except OSError:
            continue
        if here["at"] >= now - 0.05 and here["path"] == file["path"]:
            return 0
    return subprocess.call(["/usr/bin/open", page(conf, sid, name, line, last)])


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
