// The deck editor (`bin/deck-edit open`). It has two roles.
//
// As the session's page (/s/<sid>/, the address `deck-edit open` prints), it opens the deck itself from the session's
// mount, with ?edit=1: the deck's steps panel (framework 3.13.0) opens with its Edit switch on. A #slide-5-step-3 on
// the address is carried over, so an old editor link still lands on its step.
//
// Inside the deck (the panel's Edit switch loads it from /s/<sid>/assets/edit.js), it makes every text the deck marks
// data-edit="<key>" (`deck-edit open` marks every text) change on a double-click. Enter or a click elsewhere saves;
// Escape puts the old words back. A save writes the item `edit:<key>` ({key, html, text}) and queues an event on it,
// which wakes the Claude session that opened the editor: it writes the words into the deck's source
// (`deck-edit apply`) and rebuilds. window.DeckEdit = {on, off} is what the panel calls.
(() => {
  const m = location.pathname.match(/^(.*\/s\/[^/]+\/)/);
  if (!m) return;
  const base = m[1];
  const HEAD = { 'X-WebCompanion-Contract': '1', 'Content-Type': 'application/json' };
  const api = (path, method = 'GET', body) =>
    fetch(base + path, { method, headers: HEAD, body: body === undefined ? undefined : JSON.stringify(body) })
      .then(r => r.ok ? r.json() : r.text().then(t => { throw new Error(r.status + ' ' + t); }));

  // ---- The session's page: open the deck with the panel and editing on.
  if (!window.Deck) {
    const root = document.querySelector('[data-wc-root]') || document.body;
    api('items/config').then(r => {
      const hash = /^#slide-\d+(-step-\d+)?$/.test(location.hash) ? location.hash : '#slide-1';
      location.replace(base + 'mounts/deck/' + encodeURIComponent(r.body.deck) + '?edit=1' + hash);
    }).catch(err => { root.textContent = 'The editor could not start: ' + err.message; });
    return;
  }
  if (!window.Deck.panel) {
    window.Deck.say && window.Deck.say('This deck is older than framework 3.13.0. Refresh it with inline.py.', 'bad');
    return;
  }

  // ---- Inside the deck.
  const say = (t, cls) => window.Deck.say(t, cls);
  const text = el => {
    const w = document.createTreeWalker(el, NodeFilter.SHOW_TEXT), out = [];
    while (w.nextNode()) out.push(w.currentNode.nodeValue);
    return out.join(' ').replace(/\s+/g, ' ').trim();
  };
  let live = false;
  function onDbl(e) {
    const el = e.target.closest && e.target.closest('[data-edit]');
    if (!el || el.isContentEditable || el.closest('.steps-panel')) return;
    e.preventDefault(); e.stopPropagation();
    edit(el);
  }
  // a link's words are edited like any other: the first click of the double-click must not follow it
  function onClick(e) {
    const a = e.target.closest && e.target.closest('a[href]');
    if (a && (a.closest('[data-edit]') || a.querySelector('[data-edit]'))) { e.preventDefault(); e.stopPropagation(); }
  }
  function on() {
    if (live) return;
    live = true;
    document.body.classList.add('deck-editing');
    document.addEventListener('dblclick', onDbl, true);
    document.addEventListener('click', onClick, true);
  }
  function off() {
    if (!live) return;
    const open = document.querySelector('[data-edit][contenteditable=true]');
    if (open) open.blur();   // a text being edited is saved, as a click elsewhere would
    live = false;
    document.body.classList.remove('deck-editing');
    document.removeEventListener('dblclick', onDbl, true);
    document.removeEventListener('click', onClick, true);
  }
  // Every key and click on the text being edited stays with it, so the deck's own keys (Space advances, S closes the
  // panel) never fire while typing.
  function edit(el) {
    const before = el.innerHTML, sel = document.getSelection();
    // plain words are selected whole; with code, a line break or a link inside, only the word that was double-clicked is,
    // so typing never wipes the parts around it
    let range = el.children.length && sel.rangeCount && el.contains(sel.anchorNode) ? sel.getRangeAt(0).cloneRange() : null;
    if (!range) { range = document.createRange(); range.selectNodeContents(el); if (el.children.length) range.collapse(false); }
    el.contentEditable = 'true';
    el.focus();
    sel.removeAllRanges(); sel.addRange(range);
    const stop = e => e.stopPropagation();
    const paste = e => {
      // plain text only: a paste never brings another page's styles into the deck
      e.preventDefault();
      document.execCommand('insertText', false, (e.clipboardData || window.clipboardData).getData('text/plain'));
    };
    const done = async (keep) => {
      el.removeEventListener('blur', onBlur); el.removeEventListener('keydown', onKey); el.removeEventListener('paste', paste);
      ['click', 'mousedown', 'keyup', 'keypress'].forEach(t => el.removeEventListener(t, stop));
      el.removeAttribute('contenteditable');
      if (!keep) { el.innerHTML = before; return; }
      el.innerHTML = el.innerHTML.replace(/&nbsp;/g, ' ').replace(/<br\s*\/?>\s*$/i, '').trim();
      if (el.innerHTML === before) return;
      const k = el.dataset.edit, t = text(el);
      say('Saving ' + k + '…');
      try {
        await api('items/' + encodeURIComponent('edit:' + k), 'PUT', { key: k, html: el.innerHTML, text: t, deck: location.pathname });
        await api('api/submit', 'POST', { anchor: 'edit:' + k, text: 'Edited ' + k + ': ' + t });
        say('Saved ' + k + '. Claude writes it into the deck.', 'ok');
        window.Deck.refresh();
      } catch (err) { say('Not saved: ' + err.message, 'bad'); el.innerHTML = before; }
    };
    const onBlur = () => done(true);
    const onKey = e => {
      e.stopPropagation();
      if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); el.blur(); }
      else if (e.key === 'Escape') { e.preventDefault(); el.removeEventListener('blur', onBlur); done(false); }
    };
    el.addEventListener('paste', paste);
    el.addEventListener('blur', onBlur); el.addEventListener('keydown', onKey);
    ['click', 'mousedown', 'keyup', 'keypress'].forEach(t => el.addEventListener(t, stop));
  }
  window.DeckEdit = { on, off };
})();
