const assert = require('assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { execFileSync } = require('child_process');
const { loadExtension, Uri } = require('./fakeVscode');

describe('smart diff', () => {
  let ext, repo, file;
  const git = (...args) => execFileSync('git', ['-C', repo, '-c', 'user.name=alex', '-c', 'user.email=alex@example.org', ...args],
    { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'], env: { ...process.env, GIT_CONFIG_GLOBAL: '/dev/null' } }).trim();
  const commit = (text, message, when) => {
    fs.writeFileSync(file, text);
    git('add', '.');
    execFileSync('git', ['-C', repo, '-c', 'user.name=alex', '-c', 'user.email=alex@example.org', 'commit', '-qm', message],
      { env: { ...process.env, GIT_CONFIG_GLOBAL: '/dev/null', GIT_AUTHOR_DATE: when, GIT_COMMITTER_DATE: when } });
  };
  const press = async (cmd = 'petrosMakris.smartDiff') => {
    ext.seen.executed.length = 0;
    await ext.seen.commands[cmd]();
    const [, left, right, title] = ext.seen.executed.find(([name]) => name === 'vscode.diff') || [];
    const side = (u) => (u.scheme === 'file' ? 'working copy' : JSON.parse(Buffer.from(u.query, 'base64').toString()).ref);
    return left && { left: side(left), right: side(right), title };
  };

  beforeEach(() => {
    repo = fs.realpathSync(fs.mkdtempSync(path.join(os.tmpdir(), 'smart diff ')));
    file = path.join(repo, 'Order.java');
    git('init', '-q');
    commit('one\n', 'Add the order', '2026-12-01T10:00:00');
    commit('two\n', 'Check the order', '2026-12-02T10:00:00');
    commit('three\n', 'Rename the check', '2026-12-03T10:00:00');
    ext = loadExtension();
    require('../src/smartDiff').register(ext.context);
    ext.vscode.window.activeTextEditor = { document: { uri: Uri.file(file) } };
  });
  afterEach(() => { ext.unload(); fs.rmSync(repo, { recursive: true, force: true }); });

  it('shows the last commit of a clean file, then walks back and wraps', async () => {
    const [c3, c2, c1] = git('log', '--format=%H').split('\n');
    const first = await press();
    assert.deepStrictEqual([first.left, first.right], [c2, c3]);
    assert.match(first.title, /^Order\.java · last commit · 3 Dec · Rename the check · [0-9a-f]{8}$/);
    const second = await press();
    assert.deepStrictEqual([second.left, second.right], [c1, c2]);
    assert.match(second.title, /2 commits back/);
    const wrapped = await press();
    assert.deepStrictEqual([wrapped.left, wrapped.right], [c2, c3]);
    const back = await press('petrosMakris.smartDiffBack');
    assert.deepStrictEqual([back.left, back.right], [c1, c2]);
  });

  it('shows the uncommitted change first when there is one', async () => {
    const [c3] = git('log', '--format=%H').split('\n');
    fs.writeFileSync(file, 'four\n');
    const first = await press();
    assert.deepStrictEqual([first.left, first.right], [c3, 'working copy']);
    assert.match(first.title, /uncommitted · your change/);
  });
});
