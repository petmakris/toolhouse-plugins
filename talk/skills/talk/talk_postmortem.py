"""A call's postmortem: a bounded log of what happened in it, from every part that takes a hand in an answer.

A call shows answers on a stage: the server builds the boards and the audio, the call page plays the voice and tells the
stage which frame to show, the stage draws the boards and moves the world, the world engine runs each cue, and a live page
inside the world is opened, scrolled and clicked. When something looks wrong (a flash at an answer's start, a page that does
not follow the voice), nobody can see which of them did what. Each part records what it did, always, and this module keeps
the log in the call's notes folder as `postmortem.jsonl` (one entry per line, capped, the oldest dropped).

The entries and the query are the wire format of the `@petmakris/postmortem` library (npmjs.com/package/@petmakris/postmortem, its
README, "Wire format"): this file is the Python side of it, for Talk's server, which is Python. The browser half of the
library (the recorder, the relay up out of the stage's frame and the world's, the batching, the Report a problem control) is
served to the call page and vendored in the stage at one version; the page's batches arrive at POST /api/postmortem/ingest and
are checked here the way the library's Node half checks them (`make_entry`). Kept deliberately small: no test cycle (the
Report a problem control replaces it), no sessions route. Change this file and the library's `src/core.js` together.

Recording never raises: a postmortem that breaks a call is worse than none.
"""
from __future__ import annotations

import collections
import datetime as dt
import json
import math
import os
import re
import threading
import time
from pathlib import Path
from typing import Callable

FILE = "postmortem.jsonl"
KEEP = 6000                   # entries kept: the oldest are dropped past this
LEVELS = ("debug", "info", "warn", "error")
NAMED_IDS = ("userId", "sessionId", "turnId", "requestId", "wsConnectionId")
DEFAULT_LIMIT, MAX_LIMIT = 1000, 10000
MAX_DATA_CHARS, MAX_STRING, SKEW_MS = 4000, 500, 600000
MAX_BATCH = 1000
TOKEN = re.compile(r"[A-Za-z][A-Za-z0-9_.:/-]{0,63}")
REDACT_KEYS = {"password", "passwd", "secret", "token", "accesstoken", "refreshtoken", "authorization", "cookie", "apikey",
               "api_key", "api-key", "x-api-key", "set-cookie", "credential", "credentials", "privatekey"}
LEVEL_ORDER = {name: i for i, name in enumerate(LEVELS)}


def _compact(value) -> str:
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"))


def small(value, depth: int = 0):
    """`value` made safe to keep: strings cut, lists and objects short and shallow (the library's `small`)."""
    if isinstance(value, str):
        return value if len(value) <= MAX_STRING else value[:MAX_STRING] + "..."
    if value is None or isinstance(value, bool):
        return value
    if isinstance(value, int):
        return value
    if isinstance(value, float):
        if not math.isfinite(value):
            return str(value)
        return int(value) if value == int(value) and abs(value) < 1e15 else round(value, 3)
    if depth >= 4:
        return str(value)[:80]
    if isinstance(value, (list, tuple)):
        return [small(v, depth + 1) for v in list(value)[:40]]
    if isinstance(value, dict):
        return {str(k)[:48]: small(v, depth + 1) for k, v in list(value.items())[:40]}
    return str(value)[:MAX_STRING]


def redact(value, depth: int = 0):
    if depth > 8:
        return "[deep]"
    if isinstance(value, list):
        return [redact(v, depth + 1) for v in value]
    if isinstance(value, dict):
        return {k: ("[redacted]" if str(k).lower() in REDACT_KEYS else redact(v, depth + 1)) for k, v in value.items()}
    return value


def _ids(raw) -> dict | None:
    if not isinstance(raw, dict):
        return None
    out = {}
    for k, v in list(raw.items())[:16]:
        if not isinstance(k, str) or not TOKEN.fullmatch(k):
            continue
        if isinstance(v, str):
            out[k] = v[:80]
        elif isinstance(v, (int, float)) and not isinstance(v, bool) and math.isfinite(v):
            out[k] = int(v) if float(v) == int(v) else v
    return out or None


def make_entry(raw, now_ms: float | None = None) -> dict | None:
    """One entry as the buffer keeps it, from what a writer sent (never trusted); None when it is not an entry."""
    now_ms = time.time() * 1000 if now_ms is None else now_ms
    if not isinstance(raw, dict):
        return None
    source, kind = raw.get("source"), raw.get("kind")
    if not (isinstance(source, str) and TOKEN.fullmatch(source) and isinstance(kind, str) and TOKEN.fullmatch(kind)):
        return None
    t = raw.get("capturedAt")
    t = float(t) if isinstance(t, (int, float)) and not isinstance(t, bool) and math.isfinite(t) else now_ms
    if abs(t - now_ms) > SKEW_MS:
        t = now_ms
    label = raw.get("label")
    entry: dict = {"capturedAt": round(t), "source": source, "kind": kind,
                   "level": raw["level"] if raw.get("level") in LEVELS else "info",
                   "namespace": str(raw["namespace"])[:60] if isinstance(raw.get("namespace"), str) else "",
                   "label": label[:120] if isinstance(label, str) and label else kind}
    for k in NAMED_IDS:
        v = raw.get(k)
        if (isinstance(v, str) and v) or (isinstance(v, (int, float)) and not isinstance(v, bool) and math.isfinite(v)):
            entry[k] = v[:80] if isinstance(v, str) else v
    ids = _ids(raw.get("ids"))
    if ids:
        entry["ids"] = ids
    data = raw.get("data")
    if data is not None:
        d = small(data) if isinstance(data, dict) else {"value": small(data)}
        if len(_compact(d)) > MAX_DATA_CHARS:
            d = {"cut": True, "keys": list(d)[:40]}
        entry["data"] = redact(d)
    if isinstance(raw.get("file"), str):
        entry["file"] = raw["file"][:120]
    return entry


# -- the query: the library's parseFilter / applyFilter / pick ----------------------------------------------------------------

def parse_time(raw, now_ms: float | None = None) -> float | None:
    """`since` / `until`: ms ago (a number up to a day), `90s` `10m` `2h` `1d` ago, Unix seconds, Unix ms or an ISO time."""
    if raw is None or str(raw).strip() == "":
        return None
    now_ms = time.time() * 1000 if now_ms is None else now_ms
    s = str(raw).strip()
    m = re.fullmatch(r"(\d+(?:\.\d+)?)\s*([smhd])", s)
    if m:
        return now_ms - float(m.group(1)) * {"s": 1e3, "m": 6e4, "h": 36e5, "d": 864e5}[m.group(2)]
    try:
        n = float(s)
    except ValueError:
        try:
            return dt.datetime.fromisoformat(s.replace("Z", "+00:00")).timestamp() * 1000
        except ValueError:
            raise ValueError(f"not a time: {s} (use 10m, 90s, a Unix time or an ISO time)") from None
    if n <= 86400000:
        return now_ms - n
    return n * 1000 if n < 1e11 else n


def _csv(v) -> list[str]:
    return [x.strip() for x in str(v).split(",") if x.strip()] if v not in (None, "") else []


def parse_filter(q: dict, now_ms: float | None = None) -> dict:
    """The filter a query string (a dict of strings) asks for. ValueError, with the reason, for a bad value."""
    f: dict = {}
    since, until = parse_time(q.get("since"), now_ms), parse_time(q.get("until"), now_ms)
    if since is not None:
        f["since"] = since
    if until is not None:
        f["until"] = until
    for k in NAMED_IDS:
        if q.get(k) not in (None, ""):
            f[k] = float(q[k]) if k == "userId" and re.fullmatch(r"-?\d+(\.\d+)?", str(q[k])) else str(q[k])
    if q.get("ids"):
        f["ids"] = {}
        for pair in _csv(q["ids"]):
            at = pair.find(":")
            if at < 1:
                raise ValueError(f"ids is key:value pairs, not {pair}")
            v = pair[at + 1:]
            f["ids"][pair[:at]] = float(v) if re.fullmatch(r"-?\d+(\.\d+)?", v) else v
    if q.get("kind"):
        f["kind"] = _csv(q["kind"])
    if q.get("source"):
        f["source"] = _csv(q["source"])
    if q.get("level"):
        if q["level"] not in LEVELS:
            raise ValueError(f"level is one of {', '.join(LEVELS)}")
        f["level"] = q["level"]
    if q.get("namespace"):
        f["namespace"] = str(q["namespace"])
    if q.get("q"):
        f["q"] = str(q["q"])
    if q.get("limit") not in (None, ""):
        try:
            f["limit"] = int(float(q["limit"]))
        except ValueError:
            raise ValueError(f"limit must be a number, not {q['limit']}") from None
    return f


def _kind_matches(kinds: list[str], kind: str) -> bool:
    return any(kind.startswith(w.rstrip("*")) if w.endswith((".", "*")) else kind == w for w in kinds)


def _id_of(e: dict, k: str):
    ids = e.get("ids")
    return ids[k] if ids and k in ids else e.get(k)


def apply_filter(entries, f: dict) -> list[dict]:
    low = LEVEL_ORDER[f["level"]] if f.get("level") else -1
    needle = f["q"].lower() if f.get("q") else ""
    sources = set(f.get("source") or ())
    kinds = f.get("kind") or []
    out = []
    for e in entries:
        if "since" in f and e["capturedAt"] < f["since"]:
            continue
        if "until" in f and e["capturedAt"] > f["until"]:
            continue
        if any(k in f and e.get(k) != f[k] for k in NAMED_IDS):
            continue
        if any(_id_of(e, k) != v for k, v in (f.get("ids") or {}).items()):
            continue
        if sources and e["source"] not in sources:
            continue
        if kinds and not _kind_matches(kinds, e["kind"]):
            continue
        if low >= 0 and LEVEL_ORDER[e["level"]] < low:
            continue
        if "namespace" in f and e["namespace"] != f["namespace"]:
            continue
        if needle and needle not in f"{e['label']} {e['kind']} {_compact(e['data']) if e.get('data') else ''}".lower():
            continue
        out.append(e)
    return out


def pick(matched: list, limit) -> list:
    n = max(1, min(MAX_LIMIT, limit if isinstance(limit, int) else DEFAULT_LIMIT))
    return matched[len(matched) - n:] if len(matched) > n else matched


# -- the text form -----------------------------------------------------------------------------------------------------------

def format_line(e: dict) -> str:
    stamp = dt.datetime.fromtimestamp(e["capturedAt"] / 1000, dt.timezone.utc).strftime("%H:%M:%S.%f")[:-3]
    ns = f" [{e['namespace']}]" if e.get("namespace") else ""
    data = f" {_compact(e['data'])}" if e.get("data") else ""
    corr = []
    if e.get("sessionId"):
        corr.append(f"s={e['sessionId']}")
    if e.get("turnId"):
        corr.append(f"t={e['turnId']}")
    if e.get("requestId"):
        corr.append(f"r={e['requestId']}")
    if e.get("userId") is not None:
        corr.append(f"u={e['userId']}")
    corr += [f"{k}={v}" for k, v in (e.get("ids") or {}).items()]
    return f"{stamp} [{e['source']}/{e['level']}]{ns} {e['label']}{data}{' [' + ' '.join(corr) + ']' if corr else ''}"


def format_text(entries: list[dict]) -> str:
    shared = {e["sessionId"] for e in entries if e.get("sessionId")}
    head = [f"{len(entries)} entries"] + ([f"sessionId={next(iter(shared))}"] if len(shared) == 1 else [])
    return "\n".join([f"=== Postmortem Snapshot ({', '.join(head)}) ===", "", *(format_line(e) for e in entries)])


# -- one call's log ------------------------------------------------------------------------------------------------------------

class Postmortem:
    """One call's log. `folder` gives the call's notes folder (it can change while the call lives: a call made from the page
    gets its note later); with no folder the log lives in memory alone."""

    def __init__(self, call_id: str | Callable[[], str], folder: Callable[[], Path | None], keep: int = KEEP):
        self._id = call_id if callable(call_id) else (lambda: call_id)
        self._folder = folder
        self.keep = keep
        self.trim_at = keep + keep // 2   # the file is rewritten to the last `keep` when it holds this many lines
        self.entries: collections.deque = collections.deque(maxlen=keep)
        self.lock = threading.Lock()
        self.loaded = False
        self.lines = 0      # lines the file holds, counted here so a trim never reads it
        self.dropped = 0    # entries refused or lost (a bad batch, a full disk)
        self.next_id = 1

    def path(self) -> Path | None:
        folder = self._folder()
        return Path(folder) / FILE if folder else None

    def _load(self) -> None:
        """The entries a server before this one left in the file (a restart carries the call over with its past)."""
        if self.loaded:
            return
        self.loaded = True
        path = self.path()
        if path is None or not path.is_file():
            return
        try:
            lines = path.read_text(encoding="utf-8").splitlines()
        except OSError:
            return
        self.lines = len(lines)
        kept = []
        for line in lines[-self.keep:]:
            try:
                row = json.loads(line)
            except ValueError:
                continue
            if isinstance(row, dict) and "source" in row and isinstance(row.get("capturedAt"), (int, float)):
                kept.append(row)
        self.entries = collections.deque(kept + list(self.entries), maxlen=self.keep)
        self.next_id = max([e.get("id", 0) for e in self.entries] + [0]) + 1

    def _write(self, rows: list[dict]) -> None:
        path = self.path()
        if path is None or not rows:
            return
        try:
            path.parent.mkdir(parents=True, exist_ok=True)
            with open(path, "a", encoding="utf-8") as out:
                out.write("".join(_compact(r) + "\n" for r in rows))
            self.lines += len(rows)
            if self.lines >= self.trim_at:
                tmp = path.with_suffix(".tmp")
                tmp.write_text("".join(_compact(r) + "\n" for r in self.entries), encoding="utf-8")
                os.replace(tmp, path)
                self.lines = len(self.entries)
        except OSError:
            self.dropped += len(rows)

    def _keep(self, entries: list[dict]) -> None:
        with self.lock:
            self._load()
            for e in entries:
                e["id"] = self.next_id
                self.next_id += 1
            self.entries.extend(entries)
            self._write(entries)

    def record(self, source: str, kind: str, data: dict | None = None, level: str = "info", label: str | None = None, **ids) -> dict | None:
        """One entry the server writes itself; the call's id is an id on it. Keyword arguments are ids (answer=3, seq=14)."""
        try:
            entry = make_entry({"source": source, "kind": kind, "level": level, "label": label, "data": data,
                                "ids": {"call": self._id(), **{k: v for k, v in ids.items() if v is not None}}})
            if entry is None:
                self.dropped += 1
                return None
            self._keep([entry])
            return entry
        except Exception:  # noqa: BLE001 - a postmortem must never break the call it records
            self.dropped += 1
            return None

    def ingest(self, raw) -> int:
        """Entries a page sent: each checked and kept (the call's id added); returns how many were kept."""
        if not isinstance(raw, list):
            return 0
        kept = []
        call = self._id()
        for r in raw[:MAX_BATCH]:
            entry = make_entry(r)
            if entry is None:
                self.dropped += 1
                continue
            entry.setdefault("ids", {}).setdefault("call", call)
            kept.append(entry)
        if kept:
            try:
                self._keep(kept)
            except Exception:  # noqa: BLE001
                self.dropped += len(kept)
                return 0
        return len(kept)

    def query(self, f: dict | None = None) -> dict:
        """{stats, entries}: the newest `limit` entries that match, oldest first."""
        f = f or {}
        with self.lock:
            self._load()
            rows = sorted(self.entries, key=lambda e: (e["capturedAt"], e.get("id", 0)))   # a page's batch can arrive late
        matched = apply_filter(rows, f)
        returned = pick(matched, f.get("limit"))
        return {"stats": {"totalInBuffer": len(rows), "matched": len(matched), "returned": len(returned),
                          "oldestCapturedAt": rows[0]["capturedAt"] if rows else None,
                          "newestCapturedAt": rows[-1]["capturedAt"] if rows else None,
                          "truncated": len(matched) > len(returned)}, "entries": returned}

    def stats(self) -> dict:
        with self.lock:
            self._load()
            rows = list(self.entries)
        return {"count": len(rows), "oldest": rows[0]["capturedAt"] if rows else None,
                "newest": rows[-1]["capturedAt"] if rows else None, "dropped": self.dropped, "keep": self.keep}
