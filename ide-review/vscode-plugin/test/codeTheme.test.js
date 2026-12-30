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

test('the editor colour theme takes every code colour from the vendored code theme', () => {
  const theme = JSON.parse(read('themes', 'Petros-Makris-color-theme.json'));
  assert.strictEqual(theme.include, '../dist/code-theme.json');
  assert.strictEqual(theme.tokenColors, undefined);
  assert.strictEqual(theme.semanticTokenColors, undefined);
  assert.strictEqual(theme.colors['editor.background'], undefined);
  assert.strictEqual(theme.colors['editor.foreground'], undefined);
  assert.match(read('build.sh'), /cp code-theme\/code-theme\.json dist\/code-theme\.json/);
});

test('every code colour of the editor theme is at least 7:1 on its black ground', () => {
  const code = JSON.parse(read('code-theme', 'code-theme.json'));
  const lum = hex => {
    const c = [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255)
      .map(v => (v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4));
    return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
  };
  const bg = lum(code.colors['editor.background']);
  const colours = [code.colors['editor.foreground'],
    ...code.tokenColors.map(r => r.settings.foreground).filter(Boolean),
    ...Object.values(code.semanticTokenColors)];
  for (const c of colours) assert.ok((lum(c) + 0.05) / (bg + 0.05) >= 7, c);
  assert.strictEqual(code.tokenColors.find(r => r.scope === 'comment').settings.foreground, '#76a561');
});
