/*! @petmakris/postmortem@0.1.0 | MIT | https://github.com/petmakris/postmortem#readme */
const version = "0.1.0";
// The parts the browser and node halves share: the entry shape, the checks on what a page sends, redaction, the query's
// filter, and the text form. Plain functions, no globals, so a page and a server read an entry the same way.
// The wire format is written in the README ("Wire format"); this file is its reference implementation.

const LEVELS = ["debug", "info", "warn", "error"];
const LEVEL_ORDER = { debug: 0, info: 1, warn: 2, error: 3 };
// tunatutor's correlation ids, kept as top-level fields; any other id (an answer, a frame, a cue) goes in `ids`.
const NAMED_IDS = ["userId", "sessionId", "turnId", "requestId", "wsConnectionId"];
const DEFAULT_LIMIT = 1000;
const MAX_LIMIT = 10000;
const MAX_DATA_CHARS = 4000;   // one entry's `data` as JSON; more is cut to its keys
const MAX_STRING = 500;        // one string inside `data`
const SKEW_MS = 600000;        // a writer's clock this far from the server's is not believed
const TOKEN = /^[A-Za-z][\w.:/-]{0,63}$/;
const ABSOLUTE_FROM_MS = 86400000;    // a number up to a day is "ms ago"
const EPOCH_MS_FROM = 1e11;           // a number from here is Unix ms, below it (and above a day) Unix seconds

const DEFAULT_REDACT_KEYS = ["password", "passwd", "secret", "token", "accesstoken", "refreshtoken", "authorization",
  "cookie", "apikey", "api_key", "api-key", "x-api-key", "set-cookie", "credential", "credentials", "privatekey"];

// ---- redaction -------------------------------------------------------------------------------------------------------

function redact(value, keys = DEFAULT_REDACT_KEYS, depth = 0) {
  const lower = new Set(keys.map((k) => String(k).toLowerCase()));
  const walk = (v, d) => {
    if (v === null || typeof v !== "object") return v;
    if (d > 8) return "[deep]";
    if (Array.isArray(v)) return v.map((x) => walk(x, d + 1));
    const out = {};
    for (const [k, x] of Object.entries(v)) out[k] = lower.has(k.toLowerCase()) ? "[redacted]" : walk(x, d + 1);
    return out;
  };
  return walk(value, depth);
}

// ---- checking what arrives -------------------------------------------------------------------------------------------

/** `value` made safe to keep: strings cut, lists and objects short and shallow, no cycles, no functions. */
function small(value, depth = 0) {
  if (typeof value === "string") return value.length > MAX_STRING ? value.slice(0, MAX_STRING) + "..." : value;
  if (value === null || typeof value === "boolean") return value;
  if (typeof value === "number") return Number.isFinite(value) ? value : String(value);
  if (value === undefined || typeof value === "function" || typeof value === "symbol") return undefined;
  if (depth >= 4) return String(value).slice(0, 80);
  if (Array.isArray(value)) return value.slice(0, 40).map((v) => small(v, depth + 1));
  if (value instanceof Error) return { name: value.name, message: small(String(value.message)), stack: small(String(value.stack || "")) };
  if (typeof value === "object") {
    const out = {};
    for (const [k, v] of Object.entries(value).slice(0, 40)) {
      const s = small(v, depth + 1);
      if (s !== undefined) out[String(k).slice(0, 48)] = s;
    }
    return out;
  }
  return String(value).slice(0, MAX_STRING);
}

function smallData(value) {
  if (value === undefined || value === null) return undefined;
  const d = value && typeof value === "object" && !Array.isArray(value) ? small(value) : { value: small(value) };
  return JSON.stringify(d).length > MAX_DATA_CHARS ? { cut: true, keys: Object.keys(d).slice(0, 40) } : d;
}

function smallIds(ids) {
  if (!ids || typeof ids !== "object") return undefined;
  const out = {};
  for (const [k, v] of Object.entries(ids).slice(0, 16)) {
    if (!TOKEN.test(k)) continue;
    if (typeof v === "string") out[k] = v.slice(0, 80);
    else if (typeof v === "number" && Number.isFinite(v)) out[k] = v;
  }
  return Object.keys(out).length ? out : undefined;
}

/**
 * One entry as the buffer keeps it, from what a writer sent (never trusted): null when it is not an entry. `id` is the
 * buffer's to give. `capturedAt` is the writer's time unless it is more than SKEW_MS from `now` (then it is `now`).
 */
function makeEntry(raw, now = Date.now(), { redactKeys = DEFAULT_REDACT_KEYS } = {}) {
  if (!raw || typeof raw !== "object") return null;
  const source = typeof raw.source === "string" && TOKEN.test(raw.source) ? raw.source : null;
  const kind = typeof raw.kind === "string" && TOKEN.test(raw.kind) ? raw.kind : null;
  if (!source || !kind) return null;
  let t = typeof raw.capturedAt === "number" && Number.isFinite(raw.capturedAt) ? raw.capturedAt : now;
  if (Math.abs(t - now) > SKEW_MS) t = now;
  const e = { capturedAt: Math.round(t), source, kind, level: LEVELS.includes(raw.level) ? raw.level : "info",
    namespace: typeof raw.namespace === "string" ? raw.namespace.slice(0, 60) : "",
    label: typeof raw.label === "string" && raw.label ? raw.label.slice(0, 120) : kind };
  for (const k of NAMED_IDS) {
    const v = raw[k];
    if ((typeof v === "string" && v) || (typeof v === "number" && Number.isFinite(v))) e[k] = typeof v === "string" ? v.slice(0, 80) : v;
  }
  const ids = smallIds(raw.ids);
  if (ids) e.ids = ids;
  const data = smallData(raw.data);
  if (data !== undefined) e.data = redactKeys ? redact(data, redactKeys) : data;
  if (typeof raw.file === "string") e.file = raw.file.slice(0, 120);
  return e;
}

// ---- the query -------------------------------------------------------------------------------------------------------

/** A time for `since` / `until`: ms ago (a number up to a day), `90s` `10m` `2h` `1d` ago, Unix seconds, Unix ms or an ISO time. */
function parseTime(raw, now = Date.now()) {
  if (raw === undefined || raw === null || String(raw).trim() === "") return null;
  const s = String(raw).trim();
  const d = /^(\d+(?:\.\d+)?)\s*([smhd])$/.exec(s);
  if (d) return now - Number(d[1]) * { s: 1e3, m: 6e4, h: 36e5, d: 864e5 }[d[2]];
  const n = Number(s);
  if (Number.isFinite(n)) return n <= ABSOLUTE_FROM_MS ? now - n : n < EPOCH_MS_FROM ? n * 1000 : n;
  const t = Date.parse(s);
  if (!Number.isFinite(t)) throw new Error(`not a time: ${s} (use 10m, 90s, a Unix time or an ISO time)`);
  return t;
}

const csv = (v) => (v === undefined || v === null || v === "" ? [] : String(v).split(",").map((x) => x.trim()).filter(Boolean));

/** The filter a request's query string (an object of strings) asks for. Throws Error with the reason for a bad value. */
function parseFilter(q = {}, now = Date.now()) {
  const f = {};
  const since = parseTime(q.since, now), until = parseTime(q.until, now);
  if (since !== null) f.since = since;
  if (until !== null) f.until = until;
  for (const k of NAMED_IDS) if (q[k] !== undefined && q[k] !== "") f[k] = k === "userId" && Number.isFinite(Number(q[k])) ? Number(q[k]) : String(q[k]);
  if (q.ids) {
    f.ids = {};
    for (const pair of csv(q.ids)) {
      const at = pair.indexOf(":");
      if (at < 1) throw new Error(`ids is key:value pairs, not ${pair}`);
      const v = pair.slice(at + 1);
      f.ids[pair.slice(0, at)] = v !== "" && Number.isFinite(Number(v)) ? Number(v) : v;
    }
  }
  if (q.kind) f.kind = csv(q.kind);
  if (q.source) f.source = csv(q.source);
  if (q.level) {
    if (!LEVELS.includes(q.level)) throw new Error(`level is one of ${LEVELS.join(", ")}`);
    f.level = q.level;
  }
  if (q.namespace) f.namespace = String(q.namespace);
  if (q.q) f.q = String(q.q);
  if (q.limit !== undefined && q.limit !== "") {
    const n = Number(q.limit);
    if (!Number.isFinite(n)) throw new Error(`limit must be a number, not ${q.limit}`);
    f.limit = n;
  }
  return f;
}

const kindMatches = (kinds, kind) => kinds.some((w) => (/[.*]$/.test(w) ? kind.startsWith(w.replace(/\*$/, "")) : kind === w));
const idOf = (e, k) => (e.ids && k in e.ids ? e.ids[k] : e[k]);

/** The entries that match every filter given, in the order they came. `kind` ending in `.` or `*` is a prefix. */
function applyFilter(entries, f = {}) {
  const min = f.level ? LEVEL_ORDER[f.level] : -1;
  const q = f.q ? f.q.toLowerCase() : "";
  const sources = f.source && f.source.length ? new Set(f.source) : null;
  const kinds = f.kind && f.kind.length ? f.kind : null;
  return entries.filter((e) => {
    if (f.since !== undefined && e.capturedAt < f.since) return false;
    if (f.until !== undefined && e.capturedAt > f.until) return false;
    for (const k of NAMED_IDS) if (f[k] !== undefined && e[k] !== f[k]) return false;
    if (f.ids) for (const [k, v] of Object.entries(f.ids)) if (idOf(e, k) !== v) return false;
    if (sources && !sources.has(e.source)) return false;
    if (kinds && !kindMatches(kinds, e.kind)) return false;
    if (min >= 0 && LEVEL_ORDER[e.level] < min) return false;
    if (f.namespace !== undefined && e.namespace !== f.namespace) return false;
    if (q && !`${e.label} ${e.kind} ${e.data ? JSON.stringify(e.data) : ""}`.toLowerCase().includes(q)) return false;
    return true;
  });
}

/** The newest `limit` of the matched entries (the end of the window is what a report wants), oldest first. */
function pick(matched, limit) {
  const n = Math.max(1, Math.min(MAX_LIMIT, Number.isFinite(limit) ? limit : DEFAULT_LIMIT));
  return matched.length > n ? matched.slice(matched.length - n) : matched;
}

// ---- the text form: one line per entry, compact enough for a person or a model to read ---------------------------------

function uniqueOrNull(values) {
  const set = new Set(values.filter((v) => v !== undefined));
  return set.size === 1 ? [...set][0] : null;
}

function formatLine(e) {
  const time = new Date(e.capturedAt).toISOString().slice(11, 23);   // HH:mm:ss.SSS, UTC
  const ns = e.namespace ? ` [${e.namespace}]` : "";
  const data = e.data ? ` ${JSON.stringify(e.data)}` : "";
  const corr = [];
  if (e.sessionId) corr.push(`s=${e.sessionId}`);
  if (e.turnId) corr.push(`t=${e.turnId}`);
  if (e.requestId) corr.push(`r=${e.requestId}`);
  if (e.userId !== undefined) corr.push(`u=${e.userId}`);
  if (e.ids) for (const [k, v] of Object.entries(e.ids)) corr.push(`${k}=${v}`);
  return `${time} [${e.source}/${e.level}]${ns} ${e.label}${data}${corr.length ? ` [${corr.join(" ")}]` : ""}`;
}

function formatText(entries) {
  const shared = uniqueOrNull(entries.map((e) => e.sessionId));
  const head = [`${entries.length} entries`];
  if (shared) head.push(`sessionId=${shared}`);
  return [`=== Postmortem Snapshot (${head.join(", ")}) ===`, "", ...entries.map(formatLine)].join("\n");
}

// The browser half: a recorder, the way up out of an iframe, the way to a server, error capture, the capture cycle's client
// and a small "Report a problem" control. Plain functions, no framework, no build step. Recording never throws and never
// waits: a full buffer drops its oldest, a full queue drops its oldest, a failed send drops the batch.

const MESSAGE_TYPE = "postmortem:entries";

// ---- the recorder -------------------------------------------------------------------------------------------------------

/**
 * A bounded buffer of what this page did. `record(source, kind, data, opts)` makes one entry (opts: label, level,
 * namespace, ids, and tunatutor's sessionId, turnId, ...); `bind(source)` gives a shorter `(kind, data, opts)`.
 * `setIds({answer: 3})` sets ids stamped on every later entry (undefined removes one). Sinks (`toServer`, `relayUp`) get each entry.
 */
function createRecorder({ capacity = 500, ids = {}, redactKeys = null, now = () => Date.now() } = {}) {
  let buffer = [];
  let context = { ...ids };
  const sinks = new Set();
  const keep = (entry) => {
    buffer.push(entry);
    if (buffer.length > capacity) buffer.splice(0, buffer.length - capacity);
    for (const sink of sinks) { try { sink(entry); } catch { /* a sink never stops the page */ } }
    return entry;
  };
  const recorder = {
    record(source, kind, data, opts = {}) {
      try {
        const own = { ...context, ...(opts.ids || {}) };
        const entry = makeEntry({ ...opts, source, kind, data, ids: own, capturedAt: now() }, now(), { redactKeys });
        return entry ? keep(entry) : null;
      } catch { return null; }
    },
    bind(source) { return (kind, data, opts) => recorder.record(source, kind, data, opts); },
    setIds(next) {
      for (const [k, v] of Object.entries(next || {})) { if (v === undefined || v === null) delete context[k]; else context[k] = v; }
      return { ...context };
    },
    context: () => ({ ...context }),
    /** Entries that came from elsewhere (an iframe): kept and passed on as they are, with their own time and source. */
    ingest(entries) {
      let n = 0;
      for (const raw of Array.isArray(entries) ? entries.slice(0, 200) : []) {
        try {
          const e = makeEntry(raw, now(), { redactKeys });
          if (e) { keep(e); n++; }
        } catch { /* skip */ }
      }
      return n;
    },
    entries: () => buffer.slice(),
    clear() { buffer = []; },
    sink(fn) { sinks.add(fn); return () => sinks.delete(fn); },
  };
  return recorder;
}

// ---- batching: one queue that flushes on a short timer, at a size, and when the page goes ---------------------------------

function batcher({ flush, flushMs, highWater, maxQueue, win }) {
  let queue = [], timer = null, dropped = 0;
  const send = () => {
    if (timer) clearTimeout(timer);
    timer = null;
    if (!queue.length) return;
    const batch = queue; queue = [];
    flush(batch);
  };
  const add = (entry) => {
    queue.push(entry);
    if (queue.length > maxQueue) { dropped += queue.length - maxQueue; queue.splice(0, queue.length - maxQueue); }
    if (queue.length >= highWater) send();
    else if (!timer) timer = setTimeout(send, flushMs);
  };
  const leave = () => send();
  if (win && win.addEventListener) { win.addEventListener("pagehide", leave); win.addEventListener("beforeunload", leave); }
  return { add, flush: leave, dropped: () => dropped,
    stop() { if (timer) clearTimeout(timer); timer = null; if (win && win.removeEventListener) { win.removeEventListener("pagehide", leave); win.removeEventListener("beforeunload", leave); } } };
}

/**
 * Send every entry of `recorder` to a server route: POST {entries: [...]} as JSON, keepalive, in small batches (at most
 * `maxBytes` a request: keepalive bodies are limited to 64 KB). A failed batch is dropped, with one console warning.
 * Returns {flush, stop, stats}.
 */
function toServer(recorder, { url, headers = {}, fetch: doFetch = globalThis.fetch, flushMs = 2000, highWater = 50, maxQueue = 512,
  maxBytes = 60000, win = globalThis.window } = {}) {
  let warned = false, sent = 0, failed = 0;
  const post = (entries) => {
    try {
      Promise.resolve(doFetch(url, { method: "POST", keepalive: true, headers: { "content-type": "application/json", ...headers },
        body: JSON.stringify({ entries }) })).then((r) => { if (r && r.ok === false) throw new Error("HTTP " + r.status); sent += entries.length; })
        .catch(() => { failed += entries.length; if (!warned) { warned = true; if (globalThis.console) console.warn("[postmortem] send failed, dropping batch"); } });
    } catch { failed += entries.length; }
  };
  const flush = (batch) => {
    let part = [], bytes = 2;
    for (const e of batch) {
      const n = JSON.stringify(e).length + 1;
      if (part.length && bytes + n > maxBytes) { post(part); part = []; bytes = 2; }
      part.push(e); bytes += n;
    }
    if (part.length) post(part);
  };
  const q = batcher({ flush, flushMs, highWater, maxQueue, win });
  const detach = recorder.sink(q.add);
  return { flush: q.flush, stop() { detach(); q.stop(); }, stats: () => ({ sent, failed, dropped: q.dropped() }) };
}

// ---- up and out of an iframe -----------------------------------------------------------------------------------------------

/** The origin of the page that holds this frame, when the browser says it (ancestorOrigins, else the referrer), else this page's own. */
function parentOrigin(win = globalThis.window) {
  try {
    const a = win.location.ancestorOrigins;
    if (a && a.length && a[0] && a[0] !== "null") return a[0];
  } catch { /* none */ }
  try { if (win.document.referrer) return new URL(win.document.referrer).origin; } catch { /* none */ }
  return win.location.origin && win.location.origin !== "null" ? win.location.origin : "*";
}

/**
 * Pass every entry of `recorder` to the page above this frame, as `{type: "postmortem:entries", entries}` by postMessage, batched.
 * `origin` is the parent's origin (the message goes to that origin only; the default is `parentOrigin()`). A page that is not
 * in a frame does nothing. The page above reads them with `listen`.
 */
function relayUp(recorder, { origin, flushMs = 250, highWater = 50, maxQueue = 512, win = globalThis.window, type = MESSAGE_TYPE } = {}) {
  if (!win || win.parent === win) return { flush() {}, stop() {} };
  const to = origin || parentOrigin(win);
  const q = batcher({ flush: (batch) => { try { win.parent.postMessage({ type, entries: batch }, to); } catch { /* a closed parent */ } },
    flushMs, highWater, maxQueue, win });
  const detach = recorder.sink(q.add);
  return { flush: q.flush, stop() { detach(); q.stop(); } };
}

/**
 * Read the entries a frame sends up (see `relayUp`) into `recorder`, which passes them on to its own sinks (so a page in the
 * middle of two frames forwards them). A message counts only when its origin is one of `origins` (a list, or a function) and,
 * with `frame` (an iframe element, or a function that gives one), only when it comes from that frame's window.
 * Returns a function that stops listening.
 */
function listen(recorder, { origins, frame, win = globalThis.window, type = MESSAGE_TYPE } = {}) {
  const allowed = typeof origins === "function" ? origins : (o) => (origins || [win.location.origin]).includes(o);
  const handler = (ev) => {
    const m = ev.data;
    if (!m || typeof m !== "object" || m.type !== type || !allowed(ev.origin)) return;
    const el = typeof frame === "function" ? frame() : frame;
    if (el && el.contentWindow !== ev.source) return;
    recorder.ingest(m.entries);
  };
  win.addEventListener("message", handler);
  return () => win.removeEventListener("message", handler);
}

// ---- what the page itself says went wrong -------------------------------------------------------------------------------------

/** Record window errors and unhandled promise rejections, as source `source` kind `error`, level `error`. */
function captureErrors(recorder, { source = "page", win = globalThis.window } = {}) {
  const onError = (ev) => recorder.record(source, "error", { message: ev.message, file: ev.filename, line: ev.lineno, col: ev.colno,
    stack: ev.error && ev.error.stack }, { level: "error", label: "window.onerror" });
  const onRejection = (ev) => recorder.record(source, "error", { reason: ev.reason instanceof Error ? ev.reason : small(ev.reason) },
    { level: "error", label: "unhandledrejection" });
  win.addEventListener("error", onError);
  win.addEventListener("unhandledrejection", onRejection);
  return () => { win.removeEventListener("error", onError); win.removeEventListener("unhandledrejection", onRejection); };
}

// ---- the capture cycle: start, reproduce, done ---------------------------------------------------------------------------------

/** A client for the cycle routes at `base` (the mount, e.g. "/api/dev/postmortem"). Every call is the person's press. */
function createCycleClient({ base, headers = { "x-dev-postmortem": "1" }, fetch: doFetch = globalThis.fetch } = {}) {
  const call = async (method, path, body) => {
    const res = await doFetch(base + path, { method, headers: { ...headers, ...(body ? { "content-type": "application/json" } : {}) },
      ...(body ? { body: JSON.stringify(body) } : {}) });
    const out = await res.json().catch(() => ({}));
    if (!res.ok) throw new Error(out.error || out.message || "HTTP " + res.status);
    return out;
  };
  return {
    start: () => call("POST", "/test-cycle/start"),          // clears the server's buffer, opens a cycle
    done: () => call("POST", "/test-cycle/done"),
    state: () => call("GET", "/test-cycle/state"),
    wait: (cycleId, timeoutMs = 300000) => call("GET", `/test-cycle/wait?cycleId=${encodeURIComponent(cycleId)}&timeoutMs=${timeoutMs}`),
    clear: () => call("POST", "/clear"),
    report: (note, marker, ids) => call("POST", "/report", { note, marker, ids }),
  };
}

// ---- the Report a problem control ----------------------------------------------------------------------------------------------

const WORDS = { button: "Report a problem", title: "Something went wrong here", placeholder: "What went wrong? (optional)", send: "Send report",
  cancel: "Cancel", sending: "Sending...", sent: "Sent. The session has it.", failed: "The report was not sent: {why}" };
const STYLE = `.pm-wrap{position:relative;display:inline-block}
.pm-btn{display:inline-grid;place-items:center;width:36px;height:36px;border-radius:50%;border:0;background:transparent;color:var(--pm-muted,var(--muted,#5F6368));cursor:pointer}
.pm-btn:hover{background:var(--pm-shade,var(--shade,rgba(0,0,0,.06)));color:var(--pm-ink,var(--ink,#202124))}
.pm-btn[aria-expanded="true"]{color:var(--pm-acc,var(--acc,#1967D2))}
.pm-btn:focus-visible,.pm-act:focus-visible,.pm-note:focus-visible{outline:2px solid var(--pm-acc,var(--acc,#1967D2));outline-offset:2px}
.pm-pop{position:absolute;top:calc(100% + 6px);right:0;z-index:30;width:min(340px,calc(100vw - 20px));box-sizing:border-box;padding:12px;border-radius:14px;
  background:var(--pm-bg,var(--panel,#fff));color:var(--pm-ink,var(--ink,#202124));border:1px solid var(--pm-line,var(--line,#DADCE0));box-shadow:0 8px 28px rgba(0,0,0,.18);
  display:flex;flex-direction:column;gap:8px;font:14px var(--pm-font,var(--sans,system-ui,sans-serif));text-align:left}
.pm-pop[hidden]{display:none}
.pm-title{margin:0;font-weight:600;font-size:14px}
.pm-note{width:100%;box-sizing:border-box;min-height:72px;resize:vertical;padding:8px 10px;border-radius:10px;border:1px solid var(--pm-line,var(--line,#DADCE0));
  background:transparent;color:inherit;font:inherit}
.pm-row{display:flex;gap:8px;justify-content:flex-end}
.pm-act{min-height:36px;padding:0 16px;border-radius:999px;border:0;background:var(--pm-shade,var(--bubble,rgba(0,0,0,.08)));color:inherit;font:inherit;cursor:pointer}
.pm-act.go{background:var(--pm-acc,var(--acc,#1967D2));color:var(--pm-on-acc,var(--on-acc,#fff))}
.pm-act:disabled{opacity:.55;cursor:default}
.pm-status{margin:0;font-size:13px;color:var(--pm-muted,var(--muted,#5F6368))}
.pm-status.bad{color:var(--pm-bad,var(--bad,#C5221F))}`;
const FLAG = '<svg width="19" height="19" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M5 21V4"/><path d="M5 4h11l-2 4 2 4H5"/></svg>';

/**
 * Mount a small "Report a problem" button in `container`. It opens a popover with an optional note and a Send button; nothing
 * happens until the person presses them. Sending records a `report` entry (source `report`) with the marker, then calls
 * `onReport({note, marker})` and/or POSTs it to `url` (`{note, marker}` as JSON, with `headers`).
 *   recorder    the recorder the marker is written to           getContext() => object, the marker's content (answer, frame, ...)
 *   words       texts, replacing the English ones               onReport    async ({note, marker}) => void; a throw shows as the failure
 * Colours come from the page's own CSS variables (--panel, --ink, --acc, ...), else neutral ones. Returns {open, close, destroy, element}.
 */
function mountReportControl(container, { recorder, getContext = () => ({}), onReport, url, headers = {}, fetch: doFetch = globalThis.fetch,
  words = {}, doc = container.ownerDocument || globalThis.document } = {}) {
  const w = { ...WORDS, ...words };
  if (!doc.getElementById("pm-style")) { const s = doc.createElement("style"); s.id = "pm-style"; s.textContent = STYLE; doc.head.appendChild(s); }
  const el = (tag, cls, text) => { const e = doc.createElement(tag); if (cls) e.className = cls; if (text) e.textContent = text; return e; };
  const wrap = el("div", "pm-wrap"), btn = el("button", "pm-btn");
  btn.type = "button"; btn.innerHTML = FLAG;
  btn.setAttribute("aria-label", w.button); btn.title = w.button; btn.setAttribute("aria-expanded", "false"); btn.setAttribute("aria-haspopup", "dialog");
  const pop = el("div", "pm-pop"); pop.hidden = true; pop.setAttribute("role", "dialog"); pop.setAttribute("aria-label", w.title);
  const note = el("textarea", "pm-note"); note.placeholder = w.placeholder; note.setAttribute("aria-label", w.placeholder);
  const status = el("p", "pm-status"); status.setAttribute("role", "status");
  const send = el("button", "pm-act go", w.send), cancel = el("button", "pm-act", w.cancel);
  send.type = cancel.type = "button";
  const row = el("div", "pm-row"); row.append(cancel, send);
  pop.append(el("p", "pm-title", w.title), note, status, row);
  wrap.append(btn, pop); container.appendChild(wrap);
  const say = (text, bad) => { status.textContent = text || ""; status.className = "pm-status" + (bad ? " bad" : ""); };
  const open = () => { pop.hidden = false; btn.setAttribute("aria-expanded", "true"); say(""); note.focus(); };
  const close = () => { pop.hidden = true; btn.setAttribute("aria-expanded", "false"); };
  btn.addEventListener("click", (ev) => { ev.stopPropagation(); pop.hidden ? open() : close(); });
  cancel.addEventListener("click", () => { close(); btn.focus(); });
  pop.addEventListener("keydown", (ev) => { if (ev.key === "Escape") { ev.stopPropagation(); close(); btn.focus(); } });
  send.addEventListener("click", async () => {
    const text = note.value.trim();
    let marker;
    try { marker = { at: Date.now(), ...getContext() }; } catch { marker = { at: Date.now() }; }
    send.disabled = true; say(w.sending);
    try {
      if (recorder) recorder.record("report", "report", { note: text, marker }, { level: "warn", label: "report" });
      if (onReport) await onReport({ note: text, marker });
      if (url) {
        const r = await doFetch(url, { method: "POST", headers: { "content-type": "application/json", ...headers }, body: JSON.stringify({ note: text, marker }) });
        if (!r.ok) throw new Error("HTTP " + r.status);
      }
      note.value = ""; say(w.sent); setTimeout(close, 1200);
    } catch (err) { say(w.failed.replace("{why}", err && err.message ? err.message : String(err)), true); }
    send.disabled = false;
  });
  return { open, close, element: wrap, destroy() { wrap.remove(); } };
}


export { version, LEVELS, NAMED_IDS, DEFAULT_LIMIT, MAX_LIMIT, MAX_DATA_CHARS, MAX_STRING, SKEW_MS, DEFAULT_REDACT_KEYS, redact, small, makeEntry, parseTime, parseFilter, applyFilter, pick, formatLine, formatText, MESSAGE_TYPE, createRecorder, toServer, parentOrigin, relayUp, listen, captureErrors, createCycleClient, mountReportControl };
