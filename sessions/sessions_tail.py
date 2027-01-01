"""`sessions tail`: the last turns of a session's transcript (Claude Code's JSONL), read by plain code.

Stdlib only, Python 3.9+.
"""
import glob
import json
import os
from datetime import datetime

import sessions_live as fl

TAIL_BYTES = 1 << 20  # what is read from the end of a transcript


def epoch(ts):
    if not isinstance(ts, str) or not ts:
        return None
    try:
        return datetime.fromisoformat(ts.replace("Z", "+00:00")).timestamp()
    except ValueError:
        return None


def find_transcript(sid, account=None):
    """`<account>/projects/*/<sid>.jsonl`, else the same under the default account; None when there is none."""
    if not sid:
        return None
    for a in (fl.account_dir(account), fl.account_dir(None)):
        hits = glob.glob(os.path.join(a, "projects", "*", sid + ".jsonl"))
        if hits:
            return max(hits, key=lambda p: os.path.getmtime(p))
    return None


def blocks(rec):
    msg = rec.get("message")
    content = msg.get("content") if isinstance(msg, dict) else None
    if isinstance(content, str):
        return [{"type": "text", "text": content}]
    return [b for b in content if isinstance(b, dict)] if isinstance(content, list) else []


def text_of(rec):
    return "\n".join(b.get("text") or "" for b in blocks(rec) if b.get("type") == "text").strip()


def is_prompt(rec):
    """A user record a person typed (not a tool result, a meta record, a command echo or a message from another
    session)."""
    if rec.get("type") != "user" or rec.get("isMeta") or rec.get("isSidechain"):
        return False
    bl = blocks(rec)
    if not bl or any(b.get("type") == "tool_result" for b in bl):
        return False
    text = text_of(rec)
    return bool(text) and not text.startswith(("<command-", "<local-command", "<task-notification")) \
        and "<cross-session-message" not in text


def records(path, offset=0):
    """(records, end) for the whole lines of `path` from byte `offset` (a last line still being written is left
    for the next read)."""
    out, pos = [], offset
    try:
        f = open(path, "rb")
    except OSError:
        return out, offset
    with f:
        f.seek(offset)
        for line in f:
            if not line.endswith(b"\n"):
                break
            pos += len(line)
            if b'"user"' not in line and b'"assistant"' not in line:
                continue
            try:
                rec = json.loads(line)
            except ValueError:
                continue
            if isinstance(rec, dict):
                out.append(rec)
    return out, pos


def tail_records(path, size=TAIL_BYTES):
    """The records of the last `size` bytes of the transcript (the first, cut line is skipped)."""
    try:
        n = os.path.getsize(path)
    except OSError:
        return []
    start = max(0, n - size)
    if start:
        with open(path, "rb") as f:
            f.seek(start)
            start += len(f.readline())
    return records(path, start)[0]


def turns(path, n=3):
    """The last `n` turns of a transcript: [{role: user|assistant, text, at}], oldest first."""
    out, prompts = [], 0
    for rec in reversed(tail_records(path)):
        if rec.get("type") == "assistant":
            text = text_of(rec)
            if text:
                out.append({"role": "assistant", "text": text, "at": epoch(rec.get("timestamp"))})
        elif is_prompt(rec):
            out.append({"role": "user", "text": text_of(rec), "at": epoch(rec.get("timestamp"))})
            prompts += 1
            if prompts >= n:
                break
    return list(reversed(out))
