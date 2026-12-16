// The deck editor: the step-through view of a deck, served by webcompanion (`bin/deck-edit open`), in which every
// text the deck marks `data-edit="<key>"` (`deck-edit open` marks every text) can be changed in place.
// Double-click the text, type, then Enter or a click elsewhere saves; Escape puts the old words back.
// A save writes the item `edit:<key>` ({key, html, text}) and queues an event on it, which wakes the Claude
// session that opened the editor: it writes the words into the deck's source (`deck-edit apply`) and rebuilds.
// The deck is served from a mount of its own folder, so the page can read it and step it as deck.js counts steps.
(() => {
  const base = location.pathname.replace(/[^/]*$/, '');           // /s/<sid>/
  const HEAD = { 'X-WebCompanion-Contract': '1', 'Content-Type': 'application/json' };
  const api = (path, method = 'GET', body) =>
    fetch(base + path, { method, headers: HEAD, body: body === undefined ? undefined : JSON.stringify(body) })
      .then(r => r.ok ? r.json() : r.text().then(t => { throw new Error(r.status + ' ' + t); }));

  const css = `
  :root{--ink:#1A1A1A;--mute:#55534e;--line:#DDD9D2;--accent:#6A4DFC;--on:#EFEBFF;--ok:#1E7A4C;--bad:#B3261E;
    --body:-apple-system,'Segoe UI','Helvetica Neue',Arial,sans-serif}
  html,body{margin:0;height:100%;background:#F2F0EC}
  main{font-family:var(--body);color:var(--ink);display:grid;grid-template-columns:1fr 380px;height:100vh}
  .stage{display:flex;align-items:center;justify-content:center;padding:20px;min-width:0}
  .box{width:100%;aspect-ratio:16/9;max-height:calc(100vh - 40px);position:relative;border-radius:10px;overflow:hidden;
    box-shadow:0 20px 50px -24px rgba(0,0,0,.4);background:#fff}
  iframe{position:absolute;inset:0;width:100%;height:100%;border:0}
  aside{border-left:1px solid var(--line);overflow:auto;padding:22px 18px;background:rgba(255,255,255,.88)}
  h1{font-size:18px;margin:0 0 4px}
  aside>p{margin:0 0 12px;color:var(--mute);font-size:13.5px;line-height:1.45}
  .status{font-size:13.5px;line-height:1.4;padding:8px 10px;border-radius:8px;background:#F4F2EE;margin-bottom:12px;min-height:19px}
  .status.ok{background:#E6F4EC;color:var(--ok)} .status.bad{background:#FBE9E7;color:var(--bad)}
  .nav{display:flex;gap:8px;margin-bottom:14px;position:sticky;top:-22px;padding:8px 0;background:inherit}
  .nav button{flex:1;font:600 14px var(--body);padding:9px;border-radius:8px;border:1px solid var(--line);background:#fff;cursor:pointer;color:var(--ink)}
  .nav button:hover{border-color:var(--accent)}
  .sl{margin:12px 0 4px;font:700 13px var(--body);color:var(--mute)} .sl b{color:var(--ink)}
  ol{list-style:none;margin:0;padding:0}
  li{display:grid;grid-template-columns:28px 1fr;gap:10px;padding:8px 10px;border-radius:10px;cursor:pointer;align-items:start}
  li:hover{background:#F4F2EE} li.on{background:var(--on)}
  li i{font-style:normal;width:24px;height:24px;border-radius:50%;background:#E7E3DC;display:flex;align-items:center;justify-content:center;font-size:12px}
  li.on i{background:var(--accent);color:#fff}
  li span{font-size:13.5px;line-height:1.35} li span em{font-style:normal;color:var(--mute)}
  li span small{display:block;margin-top:3px;font-size:12px;line-height:1.35;color:var(--mute)} li span small:empty{display:none}`;
  // inside the deck: what can be edited shows on hover, and the text being edited is framed
  const deckCss = `[data-edit]{cursor:text}
  [data-edit]:hover{outline:1.5px dashed rgba(106,77,252,.55);outline-offset:3px;border-radius:3px}
  [data-edit][contenteditable=true]{outline:2px solid #6A4DFC;outline-offset:3px;border-radius:3px;background:rgba(106,77,252,.06)}`;

  const root = document.querySelector('[data-wc-root]') || document.body;
  document.head.insertAdjacentHTML('beforeend', '<style>' + css + '</style>');
  root.innerHTML = `<div class="stage"><div class="box"><iframe id="f" title="The deck, in present mode" allow="fullscreen 'none'"></iframe></div></div>
    <aside><h1 id="t">Deck</h1>
    <p>Double-click any text to change it. Enter saves, Escape puts the old words back. Claude writes each save into the deck.</p>
    <div class="status" id="st">No edits yet.</div>
    <div class="nav"><button id="prev">&#9664; Back</button><button id="next">Next &#9654;</button></div>
    <div id="steps"></div></aside>`;
  const f = document.getElementById('f'), list = document.getElementById('steps'), st = document.getElementById('st');
  const say = (t, cls = '') => { st.textContent = t; st.className = 'status ' + cls; };
  let DECK = '', steps = [], cur = 0, busy = false;
  const wait = ms => new Promise(r => setTimeout(r, ms));

  // The deck is moved and read through its step API (framework/deck.js, API level 1: messages deck:go, deck:info, deck:ready,
  // deck:at), never through key events. A deck from before framework 3.10.0 does not answer: refresh it with inline.py.
  const OLD = "This deck's framework snapshot is older than 3.10.0 and has no step API. Refresh it with `python3 <slides skill>/framework/inline.py <deck>.html`, then reload.";
  let INFO = null;
  const waiting = [];
  window.addEventListener('message', e => {
    if (e.source !== f.contentWindow || !e.data || typeof e.data.type !== 'string') return;
    for (const w of waiting.slice()) if (w.type === e.data.type && w.ok(e.data)) { waiting.splice(waiting.indexOf(w), 1); w.done(e.data); }
    if (e.data.type === 'deck:at') stand(e.data.slide, e.data.step);
  });
  function expect(type, ok, ms) {
    return new Promise((done, fail) => {
      const w = { type, ok, done };
      waiting.push(w);
      setTimeout(() => { const k = waiting.indexOf(w); if (k >= 0) { waiting.splice(k, 1); fail(new Error(OLD)); } }, ms);
    });
  }
  function load(slideNo) {
    const ready = expect('deck:ready', () => true, 6000);
    f.addEventListener('load', arm, { once: true });
    f.src = DECK + '?t=' + Date.now() + '#present-' + slideNo;
    return ready;
  }
  function toStep(slide, step) {
    const at = expect('deck:at', m => m.slide === slide && m.step === step, 3000);
    f.contentWindow.postMessage({ type: 'deck:go', slide, step }, '*');
    return at;
  }
  function info() {
    const got = expect('deck:info', () => true, 3000);
    f.contentWindow.postMessage({ type: 'deck:info' }, '*');
    return got;
  }
  function text(el) {
    if (!el.nodeType) return el.textContent;
    const w = el.ownerDocument.createTreeWalker(el, NodeFilter.SHOW_TEXT), out = [];
    while (w.nextNode()) out.push(w.currentNode.nodeValue);
    return out.join(' ').replace(/\s+/g, ' ').trim();
  }
  function name(el) { const h = el.querySelector('b, strong, .bar span, h1, h2, h3'); return text(h || el); }

  // Editing inside the deck. Every key and click on the text being edited stays with it, so the deck's own
  // keys (Space advances in present mode) never fire while typing.
  function arm() {
    const doc = f.contentDocument;
    if (!doc || doc._armed) return;
    doc._armed = true;
    doc.head.insertAdjacentHTML('beforeend', '<style>' + deckCss + '</style>');
    doc.addEventListener('dblclick', e => {
      const el = e.target.closest && e.target.closest('[data-edit]');
      if (!el || el.isContentEditable) return;
      e.preventDefault(); e.stopPropagation();
      edit(el);
    }, true);
    // a link's words are edited like any other: the first click of the double-click must not follow it
    doc.addEventListener('click', e => {
      const a = e.target.closest && e.target.closest('a[href]');
      if (a && (a.closest('[data-edit]') || a.querySelector('[data-edit]'))) { e.preventDefault(); e.stopPropagation(); }
    }, true);
  }
  function edit(el) {
    const before = el.innerHTML, sel = el.ownerDocument.getSelection();
    // plain words are selected whole; with code, a line break or a link inside, only the word that was double-clicked is,
    // so typing never wipes the parts around it
    let range = el.children.length && sel.rangeCount && el.contains(sel.anchorNode) ? sel.getRangeAt(0).cloneRange() : null;
    if (!range) { range = el.ownerDocument.createRange(); range.selectNodeContents(el); if (el.children.length) range.collapse(false); }
    el.contentEditable = 'true';
    el.focus();
    sel.removeAllRanges(); sel.addRange(range);
    const stop = e => e.stopPropagation();
    const done = async (keep) => {
      el.removeEventListener('blur', onBlur); el.removeEventListener('keydown', onKey);
      ['click', 'mousedown', 'keyup', 'keypress'].forEach(t => el.removeEventListener(t, stop));
      el.removeAttribute('contenteditable');
      if (!keep) { el.innerHTML = before; return; }
      el.innerHTML = el.innerHTML.replace(/&nbsp;/g, ' ').replace(/<br\s*\/?>\s*$/i, '').trim();
      if (el.innerHTML === before) return;
      const k = el.dataset.edit, t = text(el);
      say('Saving ' + k + '…');
      try {
        await api('items/' + encodeURIComponent('edit:' + k), 'PUT', { key: k, html: el.innerHTML, text: t, deck: DECK });
        await api('api/submit', 'POST', { anchor: 'edit:' + k, text: 'Edited ' + k + ': ' + t });
        say('Saved ' + k + '. Claude writes it into the deck.', 'ok');
        info().then(i => { INFO = i; captions(); }, () => {});
      } catch (err) { say('Not saved: ' + err.message, 'bad'); el.innerHTML = before; }
    };
    const onBlur = () => done(true);
    const onKey = e => {
      e.stopPropagation();
      if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); el.blur(); }
      else if (e.key === 'Escape') { e.preventDefault(); el.removeEventListener('blur', onBlur); done(false); }
    };
    // plain text only: a paste never brings another page's styles into the deck
    el.addEventListener('paste', e => {
      e.preventDefault();
      el.ownerDocument.execCommand('insertText', false, (e.clipboardData || window.clipboardData).getData('text/plain'));
    });
    el.addEventListener('blur', onBlur); el.addEventListener('keydown', onKey);
    ['click', 'mousedown', 'keyup', 'keypress'].forEach(t => el.addEventListener(t, stop));
  }

  // The steps, as the step-through page lists them: each slide's opening, then each reveal.
  function build() {
    const doc = f.contentDocument;
    if (!doc) { list.textContent = 'The deck cannot be read from here.'; return; }
    if (!INFO) { list.textContent = OLD; return; }
    [...doc.querySelectorAll('.slide')].forEach((sl, s) => {
      const frags = [...sl.querySelectorAll('.frag')];
      frags.forEach((fr, k) => { fr._key = fr.dataset.frag !== undefined ? parseFloat(fr.dataset.frag) : 1e6 + k; });
      const keys = [...new Set(frags.map(fr => fr._key))].sort((a, b) => a - b);
      const known = INFO.slides[s];   // the deck's own count of steps, and its captions
      const title = text(sl.querySelector('.title, .ctitle, .dname, h1, h2') || { textContent: 'Slide ' + (s + 1) });
      const head = document.createElement('div'); head.className = 'sl';
      head.innerHTML = '<b>' + (s + 1) + '</b> · ' + title.replace(/</g, '&lt;'); list.appendChild(head);
      const ol = document.createElement('ol'); list.appendChild(ol);
      const labels = ['<em>Opens</em>'].concat(keys.map(kk => {
        const t = frags.filter(fr => fr._key === kk).map(name).filter(Boolean).join(' · ');
        return (t.length > 90 ? t.slice(0, 88) + '…' : t || 'a drawing').replace(/</g, '&lt;');
      }));
      while (labels.length <= known.total) labels.push('<em>The whole slide</em>');
      labels.forEach((lab, k) => {
        const n = steps.length; steps.push({ slide: s + 1, k });
        const li = document.createElement('li'); li.innerHTML = '<i>' + (k || '·') + '</i><span>' + lab + '<small></small></span>';
        li.onclick = () => go(n); ol.appendChild(li); steps[n].li = li;
      });
    });
    captions();
    mark();
  }
  // Under each step, the words the deck says there: from the deck's own answer, asked again after a save.
  function captions() { steps.forEach(x => { x.li.querySelector('small').textContent = INFO.slides[x.slide - 1].captions[x.k] || ''; }); }
  function mark() { steps.forEach((x, n) => x.li.classList.toggle('on', n === cur)); steps[cur] && steps[cur].li.scrollIntoView({ block: 'nearest' }); }
  async function go(n) {
    if (busy || n < 0 || n >= steps.length) return; busy = true;
    try { await toStep(steps[n].slide, steps[n].k); cur = n; mark(); } catch (err) { say(err.message, 'bad'); }
    busy = false;
  }
  // The address holds the step on screen (#slide-5-step-3), whoever moved the deck, so a refresh or a copied link opens there.
  let placed = false;   // not before the list is built and the address has been read
  function place() {
    const m = /^#slide-(\d+)(?:-step-(\d+))?$/.exec(location.hash);
    if (!m) return -1;
    const n = steps.findIndex(x => x.slide === +m[1] && x.k === +(m[2] || 0));
    return n >= 0 ? n : steps.findIndex(x => x.slide === +m[1]);   // a step the slide no longer has: the slide's start
  }
  function stand(slide, k) {
    const n = placed ? steps.findIndex(x => x.slide === slide && x.k === k) : -1;
    if (n < 0) return;
    cur = n; mark();
    history.replaceState(history.state, '', '#slide-' + slide + (k ? '-step-' + k : ''));
  }
  async function start() {
    const n = place();
    placed = true;
    if (n > 0) await go(n);
  }
  window.addEventListener('hashchange', () => { const n = place(); if (n >= 0 && n !== cur) go(n); });
  document.getElementById('next').onclick = () => go(cur + 1);
  document.getElementById('prev').onclick = () => go(cur - 1);
  document.addEventListener('keydown', e => {
    if (e.key === 'ArrowRight' || e.key === 'ArrowDown') { e.preventDefault(); go(cur + 1); }
    if (e.key === 'ArrowLeft' || e.key === 'ArrowUp') { e.preventDefault(); go(cur - 1); }
  });

  api('items/config').then(r => {
    DECK = base + 'mounts/deck/' + encodeURIComponent(r.body.deck);
    document.getElementById('t').textContent = r.body.deck.replace(/\.html$/, '');
    document.title = r.body.deck.replace(/\.html$/, '') + ' · edit';
    return load(1).then(info).then(i => { INFO = i; }, () => {});
  }).then(build).then(start).catch(err => say('The editor could not start: ' + err.message, 'bad'));
})();
