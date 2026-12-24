"""The front desk: the Claude the user talks to in a note Talk answers itself. It answers what it can at once and starts or steers
the long work in the background.

A note with no session behind it (`self_answered`) runs Claude for its long work (talk_answerer.py: one run per turn, which may
take many minutes). Every line the user says first reaches the front desk, the note's model (Opus for a note with none) with
read-only tools (Read, Grep, Glob, WebSearch, WebFetch) in the note's folder, on the note's account. It decides each line:

    answer   it answers the line itself, from what it knows, from the call, or from a quick read. The line never reaches the run.
    work     nothing runs in the background: the line becomes a turn and the run starts on it.
    add      a run works: the line is added to it (an instruction, a correction, a new request), taken up when the run ends.
    stop     the run is cancelled, as POST /api/cancel does.

The front desk and the background work are one Claude to the user (12 December 2026: "The front desk is not another persona. It is
the same thing ... I am just talking to Claude."). Everything said here is in the first person: "I am checking the logs", never
"Claude is working", "the worker" or "the session". `third_person` catches a line that slips, and such a line is never said.

It never fills silence (6 December 2026: "Got it", "I'm having the worker check" were rejected). A `work` or `add` line is said only
when the model gave a sentence that carries a fact; otherwise nothing is said and the page's ticks show the line was taken. A
question about the work's progress is answered only from the run's own facts (`facts`: its record and its stream-json output).
The one line said with no new words is `first_words`: what the run did so far, once, when it has not answered within FIRST_AT_S,
and only when it has taken a step.

Speed: one warm `claude -p --input-format stream-json` process per call (`Desk`) holds the conversation; a turn costs about 0.7 s
to its first word on Opus, against about 2 s for a cold start (measured on main, 12 December 2026). A desk that cannot start or
dies is replaced by a cold run for that line. A model that fails or is slow never means a lost line: the line goes to the work.
This file knows nothing of the server: talk.py calls `Desk`, `decide`, `facts`, `found_words` and `first_words`.
"""

from __future__ import annotations

import asyncio
import json
import os
import re
import time
from dataclasses import dataclass, field
from pathlib import Path

import talk_answerer

TOOLS = "Read,Grep,Glob,WebSearch,WebFetch"   # read-only: no Edit, Write or Bash
FIRST_AT_S = 8.0          # a run that has not answered by then gets one line of what it did so far, when it did something
STEPS_KEPT = 12           # the last steps the model is told
TEXT_KEPT = 600           # characters of the text the run wrote so far that the model is told
DESK_MODEL = "opus"       # the desk of a note that has no model of its own
HISTORY = 30              # the last lines of the call a fresh desk reads
FOUND_CHARS = 4000        # characters of a set-aside answer the desk reads to tell what it found

ANSWER, WORK, ADD, STOP = "answer", "work", "add", "stop"


def timeout_s() -> float:
    """The model's budget for one line. A quick read of a file takes several seconds; past this the line goes to the work."""
    try:
        return float(os.environ.get("TALK_FRONT_TIMEOUT") or 40)
    except ValueError:
        return 40.0


def enabled() -> bool:
    """On unless TALK_FRONT is 0, false, no or off."""
    return os.environ.get("TALK_FRONT", "1").strip().lower() not in ("0", "false", "no", "off")


RULES = """You are Claude, talking with the user by voice in Talk. Everything you say is read aloud at once. Speak in the first
person, in one to three short, plain sentences, in the language the user spoke. No markdown, no lists, no code, no file paths
read out in full.

You work in two ways, and both are you. Quick work you do now: answer from what you know, from this conversation, or from a
quick look with your read-only tools (read or search a few files in the working folder, search or read the web). Long work you
do in the background: anything that changes files, runs commands, builds or tests, reads many files, or takes more than a
minute. The background work is you too. Say "I": "I am checking the logs", "I found it", "I will look at that next". Never say
"Claude is", "the worker", "the session", "the agent" or "the background".

For each thing the user says, reply with exactly one of these words, a colon, then the words to say:
ANSWER  You answer it now, yourself. Use your tools when a quick read settles it. The answer is complete: never "let me check".
WORK    Nothing runs in the background and this needs long work: it starts now. After the colon, write one sentence only when it
        tells the user something they need (what you will check first, or a question you need answered). Otherwise write
        nothing after the colon.
ADD     Background work is running and this is an instruction, a correction, new information or a new request: it is added to
        that work, which takes it up next. Same rule for the sentence. Never answer it with "still working".
STOP    The user wants the background work stopped. Write "Stopped." after the colon.

Only your own short lines here are read aloud. The background work's answers are shown on the user's screen and can hold
tables, boards and code; never refuse a request because of how you speak.

While background work runs, anything the user asks to be done, changed, shown, written or formatted is ADD, even when it sounds
small or you think it cannot be done: the background work decides. While work runs, ANSWER is only for a question you can
answer fully now (from what you know, the conversation, a quick read, or the work's progress).

A question about the background work's progress (what is going on, how long, what did you find) is ANSWER, said only from the
FACTS you are given: a step is done only when the facts say so. Never invent progress, never promise a time, never guess what
the work will find. Never praise, never thank, never fill: "I'm on it", "working on it", "got it", "sure" and "let me check"
are not sentences to say. When an answer would be a guess about the user's own files, projects or data that your tools cannot
settle quickly, choose WORK (or ADD while work runs)."""

FOUND_RULES = """A note about my background work, not from the user: the answer below was set aside, because the user said more while I
worked, and my next answer covers what they added. Tell the user in one or two short spoken sentences, in the first person, what
that answer found, so nothing I did is silent. Only what the answer says; no markdown. Reply with the sentences alone, no
ANSWER or other word in front."""

# Stop or cancel the work, said plainly: no model is needed for these. A bare "stop" is the page's own command (pause the voice)
# and never reaches here as a turn; "stop the work", "cancel" and "cancel that" do.
STOP_WORDS = re.compile(
    r"^\W*(please\s+)?(stop|cancel|abort|halt|kill)(\s+(it|that|this|the\s+(work|run|task|job)|working|everything|all|now|please))*"
    r"\W*$|^\W*(σταμάτα|σταματα|ακύρωσε|ακυρωσε)(\s+\w+){0,2}\W*$", re.IGNORECASE)
# A question about the work in progress, for the fixed answer when the model is too slow.
ABOUT_WORK = re.compile(
    r"\b(what('?s| is| are)? (going on|happening|you doing|it doing|the status|the progress)|how long|status|progress|"
    r"are you (done|finished|still)|is it (done|finished|stuck)|where are you|still working|what did you find|any news|"
    r"τι (γίνεται|κάνεις)|πόσο (ακόμα|θα πάρει))\b", re.IGNORECASE)
# A line that speaks of the background work as someone else. The front desk and the work are one Claude: such a line is never said.
_ACTS = (r"(is|was|has|had|will|would|takes?|took|started|found|finds|picked|ended|works|worked|working|checks|checked|checking|"
         r"looks|looking|does|did|doing|on\s+it|runs?|still|answers?|answered|says|said)")
THIRD_PERSON = re.compile(
    r"\b((the\s+(worker|session|front\s*(desk|agent)|background\s+(worker|session|agent|run))|claude(?:'s|\u2019s)?)\s+" + _ACTS +
    r"|(passed?|hand(ed)?|gave|give|sent|send)\s+(it|that|this)(\s+on)?\s+to\s+(the\s+(worker|session)|claude)"
    r"|the\s+worker|(ο|το)\s+claude\s+(δουλεύει|εργάζεται|ελέγχει|βρήκε|ψάχνει))\b", re.IGNORECASE)


def third_person(words: str) -> bool:
    return bool(THIRD_PERSON.search(words or ""))


@dataclass
class Facts:
    """What the background run has done so far, read from its files."""
    running: bool = False
    task: str = ""
    elapsed_s: float = 0.0
    steps: list[str] = field(default_factory=list)
    running_now: str = ""             # the step started and not finished yet (its tool call has no result yet), else ""
    files: list[str] = field(default_factory=list)
    commands: list[str] = field(default_factory=list)
    written: str = ""
    quiet_s: float | None = None      # seconds since the run last wrote a line

    def text(self) -> str:
        """The facts as the model reads them."""
        if not self.running:
            return "Nothing runs in the background now."
        out = [f"Task I am working on in the background: {self.task or '(not known)'}", f"Working on it for: {duration(self.elapsed_s)}"]
        done = self.steps[:-1] if self.running_now else self.steps
        out.append("Steps finished, oldest first: " + ("; ".join(done[-STEPS_KEPT:]) if done else "none yet"))
        out.append("Step running now: " + (self.running_now or "none (thinking between steps)"))
        if self.files:
            out.append("Files read or changed: " + ", ".join(self.files[-STEPS_KEPT:]))
        if self.commands:
            out.append("Commands run: " + "; ".join(self.commands[-STEPS_KEPT:]))
        if self.written:
            out.append("What the background work wrote so far: " + self.written)
        if self.quiet_s is not None and self.quiet_s >= 30:
            out.append(f"The background work's last output was {duration(self.quiet_s)} ago.")
        return "\n".join(out)


def duration(seconds: float) -> str:
    s = max(0, int(seconds))
    if s < 60:
        return f"{s} seconds" if s != 1 else "1 second"
    m = s // 60
    return f"{m} minutes" if m != 1 else "1 minute"


def facts(run_dir: Path | None, now: float | None = None) -> Facts:
    """The facts of the run in `run_dir` (its record and its stream-json output). A folder with no record: not running."""
    now = time.time() if now is None else now
    record = talk_answerer.read_record(run_dir) if run_dir else None
    if not record:
        return Facts()
    got = Facts(running=True, task=" ".join(str(t) for t in record.get("said") or []).strip()[:400],
                elapsed_s=now - float(record.get("started") or now))
    out = run_dir / talk_answerer.OUT
    try:
        raw = out.read_text(errors="replace")
        got.quiet_s = now - out.stat().st_mtime
    except OSError:
        return got
    texts, open_calls, last_call = [], set(), None
    for line in raw.splitlines():
        event = talk_answerer.read_event(line)
        if not event or event.get("type") not in ("assistant", "user"):
            continue
        for block in (event.get("message") or {}).get("content") or []:
            if not isinstance(block, dict):
                continue
            if block.get("type") == "tool_result":   # only that the call ended is read, never what it gave back
                open_calls.discard(block.get("tool_use_id"))
            elif event["type"] != "assistant":
                continue
            elif block.get("type") == "text" and str(block.get("text") or "").strip():
                texts.append(" ".join(str(block["text"]).split()))
            elif block.get("type") == "tool_use":
                name = str(block.get("name"))
                args = block.get("input") if isinstance(block.get("input"), dict) else {}
                got.steps.append(talk_answerer.tool_words(name, args) or talk_answerer.STATUS_WORDS.get(name, "Working"))
                last_call = block.get("id") or f"step{len(got.steps)}"
                open_calls.add(last_call)
                path = str(args.get("file_path") or args.get("notebook_path") or "").rstrip("/")
                if path:
                    base = path.rsplit("/", 1)[-1]
                    if base not in got.files:
                        got.files.append(base)
                if name == "Bash":
                    said = " ".join(str(args.get("description") or args.get("command") or "").split())[:120]
                    if said:
                        got.commands.append(said)
    # The last step is running now when its call has no result yet; an earlier call with no result is not told as running
    if last_call is not None and last_call in open_calls:
        got.running_now = got.steps[-1]
    written = " ".join(texts)
    got.written = written if len(written) <= TEXT_KEPT else "..." + written[-TEXT_KEPT:]
    return got


def lower_first(words: str) -> str:
    return words[:1].lower() + words[1:] if words[:2] != words[:2].upper() else words


def fixed_status(f: Facts) -> str:
    """The answer to a question about the work when the model gave none: the elapsed time and the step, nothing else."""
    if not f.running:
        return NOTHING_RUNS
    if f.running_now:
        return f"I'm {duration(f.elapsed_s)} in. Now: {lower_first(f.running_now)}."
    if f.steps:
        return f"I'm {duration(f.elapsed_s)} in. The last step: {lower_first(f.steps[-1])}."
    return f"I'm {duration(f.elapsed_s)} in and have not run a step yet."


def first_words(f: Facts) -> str | None:
    """The one line said with no new words: what the run did so far, when it has not answered within FIRST_AT_S. None when it has
    taken no step: then nothing is said, since "I'm on it" holds no fact."""
    if not f.running or not f.steps:
        return None
    return f"So far: {', then '.join(lower_first(x) for x in f.steps[:2])}."


STOPPED = "Stopped. I dropped that work."
NOTHING_RUNS = "I'm not working on anything in the background now."


def quick_sort(words: str) -> str | None:
    """The sort that needs no model: a plain stop, else None."""
    return STOP if STOP_WORDS.match(words or "") else None


def fallback(words: str, f: Facts) -> tuple[str, str]:
    """The sort and the words when the model gave nothing usable. No line is lost and none is filled: while work runs, a question
    about it gets the facts and the rest is added to it; with nothing running, the line starts the work (a plain stop says nothing runs). Else in silence."""
    if f.running:
        if quick_sort(words) == STOP:
            return STOP, STOPPED
        if ABOUT_WORK.search(words or ""):
            return ANSWER, fixed_status(f)
        return ADD, ""
    if quick_sort(words) == STOP:
        return STOP, NOTHING_RUNS   # a stop with nothing running says so; it never starts work
    return WORK, ""


def clean(words: str) -> str:
    return " ".join(re.sub(r"[*_`#>]", "", str(words or "")).split()).strip()


def parse(reply: str | None) -> tuple[str, str] | None:
    """`ANSWER: words` and the like: (kind, words), or None when the reply holds no kind. `work` and `add` may have no words."""
    m = re.match(r"\W*(ANSWER|WORK|ADD|STOP|ASK|PASS)\b(?:[\s*_`]*:)?(.*)", str(reply or "").strip(), re.S | re.I)
    if not m:
        return None
    kind = {"ask": ANSWER, "pass": ADD}.get(m.group(1).lower(), m.group(1).lower())
    words = clean(m.group(2))
    if kind == ANSWER and not words:
        return None
    return kind, words


def line_of(e: dict) -> str | None:
    """One line of the call as the desk reads it, or None for a line it does not need."""
    text = " ".join(str(e.get("text") or "").split())
    if not text or e.get("withdrawn"):
        return None
    if e.get("who") == "you":
        return f"User: {text[:600]}"
    if e.get("who") == "claude":
        if e.get("front"):
            return f"Me (at once): {text[:600]}"
        tag = " (set aside, not said aloud)" if e.get("superseded") else ""
        return f"Me (after background work){tag}: {text[:1500]}"
    return None


def lines_since(entries: list[dict], after: int | None) -> list[str]:
    """The call's lines after entry `after` (all of the last HISTORY with None), the line being decided excluded by the caller."""
    picked = entries[-HISTORY:] if after is None else [e for e in entries if int(e.get("id", -1)) > after]
    return [x for e in picked if (x := line_of(e))]


def prompt_for(words: str, f: Facts, entries: list[dict], after: int | None) -> str:
    history = lines_since(entries, after)
    return ("[The background work]\n" + f.text() + "\n\n"
            + ("[The conversation so far]\n" if after is None else "[New in the conversation since you last replied]\n")
            + ("\n".join(history) or "(nothing)") + "\n\n"
            + f"[What the user just said]\n{words}\n\nReply with ANSWER, WORK, ADD or STOP, a colon, then the words.")


class Desk:
    """One warm front desk for a call: a `claude -p` that reads its messages as stream-json and keeps the conversation. One line at
    a time. `seen` is the last entry it was told, so each message carries only what is new; a new process is told the call again."""

    def __init__(self, cwd: Path, account: str | None, model: str | None = None):
        self.cwd, self.account, self.model = Path(cwd), account, model
        self.proc: asyncio.subprocess.Process | None = None
        self.lock = asyncio.Lock()
        self.seen: int | None = None
        self.started_at = 0.0

    def same(self, cwd: Path, account: str | None, model: str | None = None) -> bool:
        return Path(cwd) == self.cwd and account == self.account and model == self.model

    def argv(self, stream: bool) -> list[str]:
        base = talk_answerer.claude_command()   # the same Claude the work runs (TALK_CLAUDE_COMMAND), found off PATH too
        cmd = ([talk_answerer.claude_bin()] if base == ["claude"] else base) + ["-p", "--model", self.model or DESK_MODEL, f"--tools={TOOLS}", f"--allowedTools={TOOLS}",
               "--strict-mcp-config", "--mcp-config", '{"mcpServers":{}}', "--setting-sources", "",
               "--no-session-persistence", "--system-prompt", RULES]
        if stream:
            cmd += ["--input-format", "stream-json", "--output-format", "stream-json", "--verbose"]
        else:
            cmd += ["--output-format", "text"]
        return cmd

    def env(self) -> dict:
        env = dict(os.environ)
        env["CLAUDE_CODE_DISABLE_AUTO_MEMORY"] = "1"
        if self.account:
            env["CLAUDE_CONFIG_DIR"] = self.account
        return env

    def alive(self) -> bool:
        return self.proc is not None and self.proc.returncode is None

    async def start(self) -> bool:
        """Start the warm process when none runs. False when it cannot start."""
        if self.alive():
            return True
        self.seen = None
        try:
            self.proc = await asyncio.create_subprocess_exec(
                *self.argv(True), stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE,
                stderr=asyncio.subprocess.DEVNULL, cwd=str(self.cwd), env=self.env(), limit=1 << 24)
        except OSError as error:
            print(f"front: the desk did not start: {error}", flush=True)
            self.proc = None
            return False
        self.started_at = time.time()
        return True

    def close(self) -> None:
        if self.alive():
            try:
                self.proc.kill()
            except ProcessLookupError:
                pass
        self.proc = None
        self.seen = None

    async def warm(self, prompt: str, timeout: float) -> str | None:
        """One message to the warm process and its result's words; None when it died or was too slow (then it is closed)."""
        proc = self.proc
        try:
            proc.stdin.write((json.dumps({"type": "user", "message": {"role": "user", "content": prompt}}) + "\n").encode())
            await proc.stdin.drain()

            async def result() -> str | None:
                while True:
                    line = await proc.stdout.readline()
                    if not line:
                        return None
                    event = talk_answerer.read_event(line.decode(errors="replace"))
                    if event and event.get("type") == "result":
                        if event.get("is_error") or str(event.get("subtype") or "success") != "success":
                            print(f"front: the desk failed: {str(event.get('result') or event.get('subtype'))[:200]}", flush=True)
                            return None
                        return str(event.get("result") or "")
            got = await asyncio.wait_for(result(), timeout)
        except (OSError, ValueError, asyncio.TimeoutError, ConnectionError) as error:
            print(f"front: the desk gave no answer: {type(error).__name__}: {error}", flush=True)
            got = None
        if got is None:
            self.close()   # a process cut in the middle of a turn cannot be trusted with the next one
        return got

    async def cold(self, prompt: str, timeout: float) -> str | None:
        """One `claude -p` for this line alone, when the warm process cannot be had."""
        proc = None
        try:
            proc = await asyncio.create_subprocess_exec(
                *self.argv(False), stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE,
                stderr=asyncio.subprocess.PIPE, cwd=str(self.cwd), env=self.env())
            out, err = await asyncio.wait_for(proc.communicate(prompt.encode()), timeout)
        except (OSError, asyncio.TimeoutError) as error:
            print(f"front: a cold desk gave no answer: {type(error).__name__}: {error}", flush=True)
            if proc is not None and proc.returncode is None:
                proc.kill()
            return None
        if proc.returncode != 0:
            print(f"front: a cold desk exited {proc.returncode}: {err.decode(errors='replace').strip()[:200]}", flush=True)
            return None
        return out.decode(errors="replace")


async def warm_up(desk: Desk) -> None:
    """Start the desk before its first line, so that line finds it warm. Tests replace this."""
    async with desk.lock:
        await desk.start()


async def think(desk: Desk, make_prompt, timeout: float, newest: int | None = None) -> str | None:
    """The desk's words for one message. `make_prompt(after)` builds it from the lines after entry `after` (None: the whole call,
    for a desk that knows nothing yet). The warm process first, else one cold run with what is left of the time. Tests replace this."""
    loop = asyncio.get_running_loop()
    began = loop.time()
    async with desk.lock:
        left = timeout - (loop.time() - began)
        if left <= 0.5:
            return None
        if await desk.start():
            fresh = desk.seen is None
            got = await desk.warm(make_prompt(desk.seen), left)
            if got is not None:
                if newest is not None:
                    desk.seen = newest
                return got
            if not fresh or loop.time() - began > left / 2:
                return None
        left = timeout - (loop.time() - began)
        return await desk.cold(make_prompt(None), left) if left > 1 else None


async def decide(desk: Desk, words: str, f: Facts, entries: list[dict], line_id: int | None = None, *,
                 timeout: float | None = None) -> tuple[str, str, bool]:
    """The desk's decision on one line: (kind, words to say, from the model). Never raises. A plain stop while work runs needs no
    model; a model that fails, is slow, or speaks of the work in the third person gives `fallback`. `line_id` is the line's own
    entry, which the desk is given apart from the rest of the call."""
    if f.running and quick_sort(words) == STOP:
        return STOP, STOPPED, False
    newest = max((int(e.get("id", -1)) for e in entries), default=None)
    before = [e for e in entries if e.get("id") != line_id]
    try:
        raw = await think(desk, lambda after: prompt_for(words, f, before, after), timeout or timeout_s(), newest)
    except Exception as error:  # noqa: BLE001 - a desk that fails still loses no line
        print(f"front: {type(error).__name__}: {error}", flush=True)
        raw = None
    got = parse(raw)
    if got is not None and not f.running and got[0] == ADD:
        got = (WORK, got[1])   # the work ended meanwhile: the line starts the next
    if got is not None and got[0] == WORK and f.running:
        got = (ADD, got[1])
    if got is not None and third_person(got[1]):
        print(f"front: a line in the third person was not said: {got[1][:160]}", flush=True)
        got = None if got[0] == ANSWER else (got[0], STOPPED if got[0] == STOP else "")
    if got is None:
        kind, said = fallback(words, f)
        return kind, said, False
    if got[0] == STOP:
        return STOP, STOPPED, True
    return got[0], got[1], True


def first_sentences(text: str, n: int = 2) -> str:
    parts = re.split(r"(?<=[.!?;])\s+", " ".join(str(text or "").split()))
    return " ".join(parts[:n]).strip()


async def found_words(desk: Desk, answer: str, *, timeout: float | None = None) -> str:
    """One or two sentences of what a set-aside answer found, in the first person. Never raises: the model's words, else the
    answer's own first two sentences."""
    prompt = FOUND_RULES + "\n\n[The answer that was set aside]\n" + str(answer or "")[:FOUND_CHARS]
    try:
        raw = await think(desk, lambda after: prompt, timeout or timeout_s())
    except Exception:  # noqa: BLE001
        raw = None
    said = clean(re.sub(r"^\W*(ANSWER|SAY)\s*:", "", str(raw or ""), flags=re.I))
    if not said or third_person(said):
        said = first_sentences(talk_answerer_plain(answer))
    return said


def talk_answerer_plain(text: str) -> str:
    """An answer's words without its tags, for the fallback of `found_words`."""
    return clean(re.sub(r"\[\[.*?\]\]", " ", str(text or ""), flags=re.S))
