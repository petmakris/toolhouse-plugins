// Smart diff: how the file in the active editor has changed, the same walk as the IntelliJ plugin's.
//
// The first press shows the uncommitted change against the last commit that touched the file, or,
// with no uncommitted change, what that last commit changed. Each further press within 90 seconds
// goes one commit further back; "step back" goes one toward the working copy. Both ends wrap.
//
// Depth 0 is the working copy against revision 0; depth N is revision N against revision N-1,
// revisions newest first. A clean file starts at depth 1, since depth 0 would show no change.
const vscode = require('vscode');
const fs = require('fs');
const path = require('path');
const { blobUri, decodeBlobUri, SCHEME, git } = require('./diff');

const FORWARD = 'petrosMakris.smartDiff';
const BACK = 'petrosMakris.smartDiffBack';
const RESUME_MS = 90 * 1000;
const MAX_REVISIONS = 200;

// ---- the walk, as arithmetic --------------------------------------------------

function firstDepth(dirty) { return dirty ? 0 : 1; }
function isEmpty(levels, dirty) { return firstDepth(dirty) > levels - 1; }

function nextDepth(previous, levels, dirty, forward, now) {
  const first = firstDepth(dirty);
  const resumable = previous && previous.dirty === dirty && now >= previous.at && now - previous.at <= RESUME_MS;
  if (!resumable) return first;
  const depth = Math.min(Math.max(previous.depth, first), levels - 1);
  if (forward) return depth + 1 > levels - 1 ? first : depth + 1;
  return depth - 1 < first ? levels - 1 : depth - 1;
}

function describe(depth) {
  return depth === 0 ? 'uncommitted' : depth === 1 ? 'last commit' : `${depth} commits back`;
}

// "2 Dec · Fix the order check · d334958e": a hash alone names nothing a person remembers.
function title(hash, epochSeconds, subject, today = new Date()) {
  const day = new Date(epochSeconds * 1000);
  const date = day.toLocaleDateString('en-GB', day.getFullYear() === today.getFullYear()
    ? { day: 'numeric', month: 'short' } : { day: 'numeric', month: 'short', year: 'numeric' });
  let text = subject.trim();
  if (text.length > 60) text = text.slice(0, 59).trim() + '…';
  return `${date} · ${text} · ${hash.slice(0, 8)}`;
}

// ---- git -----------------------------------------------------------------------

async function locate(file) {
  const dir = path.dirname(file);
  const top = await git(dir, ['rev-parse', '--show-toplevel']);
  if (!top.ok) return null;
  const repo = top.stdout.trim();
  return { repo, gitPath: path.relative(fs.realpathSync(repo), fs.realpathSync(file)).split(path.sep).join('/') };
}

async function commits(repo, gitPath) {
  const res = await git(repo, ['log', `--max-count=${MAX_REVISIONS}`, '--format=%H%x1f%at%x1f%s', '--', gitPath]);
  if (!res.ok) throw new Error(res.stderr || 'git log failed');
  return res.stdout.split('\n').filter(Boolean).map((line) => {
    const [hash, at, subject] = line.split('\x1f');
    return { hash, title: title(hash, Number(at), subject || '') };
  });
}

async function isDirty(repo, gitPath) {
  const res = await git(repo, ['diff', '--quiet', 'HEAD', '--', gitPath]);
  return res.code === 1;
}

// ---- the command -----------------------------------------------------------------

// The file a press means. Inside a smart diff the focused side may be a blob at a ref:
// that side's real path is the file, so pressing again keeps walking it.
function fileOf(editor) {
  if (!editor) return null;
  const uri = editor.document.uri;
  if (uri.scheme === 'file') return uri.fsPath;
  if (uri.scheme === SCHEME) { const { repo, gitPath } = decodeBlobUri(uri); return path.join(repo, gitPath); }
  return null;
}

function register(context) {
  const walks = new Map();

  async function step(forward) {
    const file = fileOf(vscode.window.activeTextEditor);
    if (!file) { vscode.window.showInformationMessage('Smart diff works on the file in the active editor.'); return; }
    const where = await locate(file);
    const name = path.basename(file);
    if (!where) { vscode.window.showInformationMessage(`${name} is not in a git repository.`); return; }
    const [history, dirty] = await Promise.all([commits(where.repo, where.gitPath), isDirty(where.repo, where.gitPath)]);
    if (isEmpty(history.length, dirty)) {
      vscode.window.showInformationMessage(history.length === 0
        ? `${name} has never been committed, so there is no earlier version to compare with.`
        : `${name} is unchanged and has only one commit, so there is nothing to compare.`);
      return;
    }
    const now = Date.now();
    const depth = nextDepth(walks.get(file), history.length, dirty, forward, now);
    walks.set(file, { depth, dirty, at: now });

    const left = history[depth];
    const right = depth === 0 ? null : history[depth - 1];
    const shown = right ? right.title : 'your change';
    await vscode.commands.executeCommand('vscode.diff',
      blobUri(where.repo, left.hash, where.gitPath),
      right ? blobUri(where.repo, right.hash, where.gitPath) : vscode.Uri.file(file),
      `${name} · ${describe(depth)} · ${shown}`,
      { preview: true });
  }

  const guarded = (forward) => () => step(forward).catch((e) => vscode.window.showErrorMessage(`Smart diff: ${e.message}`));
  context.subscriptions.push(
    vscode.commands.registerCommand(FORWARD, guarded(true)),
    vscode.commands.registerCommand(BACK, guarded(false)),
  );
}

module.exports = { register, nextDepth, describe, title, FORWARD, BACK };
