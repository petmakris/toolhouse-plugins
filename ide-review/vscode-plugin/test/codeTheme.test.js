'use strict';
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');

const root = path.join(__dirname, '..');
const read = (...p) => fs.readFileSync(path.join(root, ...p), 'utf8');

test('the vendored code theme is 0.1.0 with its css and json', () => {
  assert.strictEqual(read('code-theme', 'VERSION').trim(), '0.1.0');
  assert.match(read('code-theme', 'code.css'), /@petmakris\/code-theme@0\.1\.0/);
  assert.strictEqual(JSON.parse(read('code-theme', 'code-theme.json')).name, 'code-theme-dark');
});

test('every variable the preview map uses is defined by code.css', () => {
  const defined = new Set([...read('code-theme', 'code.css').matchAll(/(--code-[a-z-]+)\s*:/g)].map(m => m[1]));
  const used = [...read('markdown-themes', 'code-theme-map.css').matchAll(/var\((--code-[a-z-]+)\)/g)].map(m => m[1]);
  assert.ok(used.length > 10);
  for (const v of used) assert.ok(defined.has(v), v);
});

test('no preview theme paints code in a colour of its own', () => {
  for (const f of fs.readdirSync(path.join(root, 'markdown-themes'))) {
    if (f === 'code-theme-map.css') continue;
    const css = read('markdown-themes', f);
    for (const m of css.matchAll(/html body (?:code|pre) \{([^}]*)\}/g)) {
      assert.doesNotMatch(m[1].replace(/border-left:[^;]*;/, ''), /(color|background)/, f);
    }
  }
});
