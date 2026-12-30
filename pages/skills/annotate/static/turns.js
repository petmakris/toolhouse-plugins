// The session as turns, the way a Claude Code terminal shows it: one line per
// earlier prompt, oldest first, then the prompt that made the answer on the
// page, then that answer. An earlier line opens its answer in place, frozen as
// it stood when the next prompt came (push.py stores it as __turn-<n>__). The
// prompt box is the page-level composer, held open at the foot of the window:
// what it sends is the next prompt (references/handling-events.md).
//
// A page with no turns (no __turns__ and no prompt in __doc__) is drawn as it
// always was; only the foot prompt box is added.
(function () {
  const TURNS = "__turns__";
  const TURN = (n) => `__turn-${n}__`;
  const main = document.querySelector("main.prose");
  if (!main || !window.WebCompanion) return;

  const strip = document.createElement("div");
  strip.id = "turns";
  strip.className = "turns";
  main.parentNode.insertBefore(strip, main);

  const current = document.createElement("div");
  current.className = "turn-now";
  current.hidden = true;
  main.parentNode.insertBefore(current, main);

  // The page's column moves with the measure and size settings, and its
  // parent does not centre a plain block the same way: take main's own box.
  function align() {
    const r = main.getBoundingClientRect();
    const c = getComputedStyle(main);
    const left = r.left + window.scrollX + parseFloat(c.paddingLeft) - 28;
    const width = r.width - parseFloat(c.paddingLeft) - parseFloat(c.paddingRight) + 28;
    for (const el of [strip, current]) {
      el.style.marginLeft = `${left}px`;
      el.style.width = `${width}px`;
      el.style.maxWidth = "none";
    }
  }
  new ResizeObserver(align).observe(main);
  window.addEventListener("resize", align);
  align();

  // ── The foot prompt box: the general composer, always open ─────────────
  const composer = document.getElementById("general-composer");
  const input = document.getElementById("general-input");
  if (composer && input) {
    document.body.classList.add("has-prompt-dock");
    composer.hidden = false;
    input.placeholder = "";
    input.setAttribute("aria-label", "Next prompt");
    // The toolbar's panel logic closes it on Esc; the dock stays.
    new MutationObserver(() => { if (composer.hidden) composer.hidden = false; })
      .observe(composer, { attributes: true, attributeFilter: ["hidden"] });
  }
  let sentFromHere = false;
  document.getElementById("general-send")?.addEventListener("click", () => { sentFromHere = true; });
  input?.addEventListener("keydown", (e) => {
    if ((e.metaKey || e.ctrlKey) && e.key === "Enter") sentFromHere = true;
  });

  // ── Drawing ───────────────────────────────────────────────────────────
  const md = (text) => window.AnnotatePage?.renderMarkdown
    ? window.AnnotatePage.renderMarkdown(text || "") : null;

  function partOf(body) {
    const el = document.createElement("div");
    el.className = "turn-part";
    if (body.title) {
      const h = document.createElement("h2");
      h.textContent = body.title;
      el.appendChild(h);
    }
    const kind = body.kind || "markdown";
    const content = document.createElement("div");
    if (kind === "markdown" && typeof body.markdown === "string") {
      const html = md(body.markdown);
      if (html === null) content.textContent = body.markdown; else content.innerHTML = html;
    } else if (typeof body.svg === "string" && body.svg) {
      content.className = "turn-picture";
      content.innerHTML = body.svg;
    } else if (kind === "decisions" && Array.isArray(body.spec?.decisions)) {
      const ul = document.createElement("ul");
      for (const d of body.spec.decisions) {
        const li = document.createElement("li");
        const picked = (d.options || []).find((o) => o.id === d.chosen);
        li.textContent = d.question + (picked ? ` → ${picked.label}` : "");
        ul.appendChild(li);
      }
      content.appendChild(ul);
    } else if (kind === "jobs" && Array.isArray(body.spec?.jobs)) {
      const ul = document.createElement("ul");
      for (const j of body.spec.jobs) {
        const li = document.createElement("li");
        li.textContent = `${j.title || j.id}${j.status ? ` · ${j.status}` : ""}`;
        ul.appendChild(li);
      }
      content.appendChild(ul);
    } else if (typeof body.markdown === "string") {
      content.textContent = body.markdown;
    }
    el.appendChild(content);
    return el;
  }

  function fill(bodyEl, turn) {
    bodyEl.textContent = "";
    const blocks = (turn && turn.blocks) || {};
    for (const id of (turn && turn.order) || []) {
      if (blocks[id]) bodyEl.appendChild(partOf(blocks[id]));
    }
  }

  const open = new Set();      // turn numbers the reader opened
  let turns = {};              // n -> stored turn
  let index = [];              // [{n, prompt}]
  let shown = -1;              // how many earlier turns were drawn

  const chevron = '<svg viewBox="0 0 24 24" aria-hidden="true"><polyline points="9 6 15 12 9 18"/></svg>';

  function row(t) {
    const wrap = document.createElement("section");
    wrap.className = "turn";
    wrap.dataset.turn = String(t.n);
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "turn-row";
    btn.innerHTML = chevron;
    const words = document.createElement("span");
    words.className = "turn-prompt";
    words.textContent = t.prompt || "…";
    btn.appendChild(words);
    const body = document.createElement("div");
    body.className = "turn-body";
    const isOpen = open.has(t.n);
    btn.setAttribute("aria-expanded", String(isOpen));
    body.hidden = !isOpen;
    if (isOpen) fill(body, turns[t.n]);
    btn.addEventListener("click", () => {
      const now = body.hidden;
      body.hidden = !now;
      btn.setAttribute("aria-expanded", String(now));
      if (now) { open.add(t.n); fill(body, turns[t.n]); } else open.delete(t.n);
    });
    wrap.append(btn, body);
    return wrap;
  }

  function draw(prompt) {
    strip.textContent = "";
    for (const t of index) strip.appendChild(row(t));
    const has = index.length > 0 || !!prompt;
    document.body.classList.toggle("has-turns", has);
    current.hidden = !prompt;
    current.textContent = prompt || "";
    if (index.length > shown && shown >= 0 && sentFromHere) {
      current.scrollIntoView({ block: "start", behavior: "smooth" });
    }
    if (index.length > shown) sentFromHere = false;
    shown = index.length;
  }

  let pending = null;
  async function refresh() {
    try {
      const snap = await window.WebCompanion.api.fetchJSON("items");
      const doc = (snap.__doc__ && snap.__doc__.body) || {};
      const rows = snap[TURNS]?.body?.turns;
      index = Array.isArray(rows) ? rows.filter((r) => r && Number.isInteger(r.n)) : [];
      turns = {};
      for (const t of index) turns[t.n] = snap[TURN(t.n)]?.body || null;
      draw(typeof doc.prompt === "string" ? doc.prompt : "");
    } catch (e) {
      console.error("annotate turns:", e);
    }
  }
  const soon = () => { clearTimeout(pending); pending = setTimeout(refresh, 60); };
  document.addEventListener("annotate:rendered", soon);
  refresh();

  // ── Asking about words in an earlier answer ───────────────────────────
  // An earlier answer is never rewritten: words selected in it go into the
  // prompt box as a quote, and the next prompt asks about them.
  const ask = document.createElement("button");
  ask.type = "button";
  ask.className = "turn-ask";
  ask.textContent = "Ask";
  ask.hidden = true;
  document.body.appendChild(ask);
  let quote = "";

  document.addEventListener("mouseup", (e) => {
    if (e.target === ask) return;
    setTimeout(() => {
      const sel = window.getSelection();
      const text = sel ? sel.toString().trim() : "";
      const node = sel && sel.rangeCount ? sel.getRangeAt(0).commonAncestorContainer : null;
      const el = node && (node.nodeType === 1 ? node : node.parentElement);
      if (!text || !el || !el.closest(".turn-body")) { ask.hidden = true; return; }
      const r = sel.getRangeAt(0).getBoundingClientRect();
      quote = text;
      ask.style.top = `${window.scrollY + r.bottom + 6}px`;
      ask.style.left = `${window.scrollX + r.left}px`;
      ask.hidden = false;
    }, 0);
  });
  ask.addEventListener("click", () => {
    ask.hidden = true;
    if (!input) return;
    const quoted = quote.split("\n").map((l) => "> " + l).join("\n") + "\n\n";
    input.value = (input.value.trim() ? input.value.trimEnd() + "\n\n" : "") + quoted;
    input.dispatchEvent(new Event("input"));
    window.getSelection()?.removeAllRanges();
    input.focus();
    input.setSelectionRange(input.value.length, input.value.length);
  });
})();
