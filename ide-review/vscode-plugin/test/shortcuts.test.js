const assert = require('assert');
const { loadExtension } = require('./fakeVscode');

describe('the Shortcuts panel', () => {
  it('shows the shortcuts page with the VS Code filter on, in one panel', () => {
    const ext = loadExtension();
    require('../src/shortcuts').register(ext.context);
    ext.seen.commands['petrosMakris.showShortcuts']();
    ext.seen.commands['petrosMakris.showShortcuts']();
    assert.strictEqual(ext.seen.panels.length, 1);
    const [panel] = ext.seen.panels;
    assert.strictEqual(panel.revealed, 1);
    assert.match(panel.webview.html, /<iframe src="https:\/\/shortcuts\.mac\/\?app=vscode&embed=1&theme=dark"/);
    assert.match(panel.webview.html, /frame-src https:\/\/shortcuts\.mac;/);
    assert.strictEqual(panel.column, -1);
    panel.receive('close');
    assert.ok(panel.disposed);
    ext.unload();
  });
});
