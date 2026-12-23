// The Shortcuts tab: the shortcuts page (env's ide-keymap service) with VS Code's filter on, in the whole editor area.
// Escape on an empty search closes it: the page posts "shortcuts:close" to this frame, which tells the extension.
// The page reads the keymap on every load, so each opening shows the current list.
const vscode = require('vscode');

const COMMAND = 'petrosMakris.showShortcuts';

function pageUrl() {
  const base = vscode.workspace.getConfiguration('petrosMakris').get('shortcutsUrl') || 'https://shortcuts.mac/';
  // VS Code's own theme, which can differ from the Mac's: Light is 1, HighContrastLight 4.
  const kind = vscode.window.activeColorTheme && vscode.window.activeColorTheme.kind;
  const theme = kind === 1 || kind === 4 ? 'light' : 'dark';
  return new URL(`?app=vscode&embed=1&theme=${theme}`, base).toString();
}

function html(url) {
  const origin = new URL(url).origin;
  return `<!DOCTYPE html>
<html><head><meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; frame-src ${origin}; style-src 'unsafe-inline'; script-src 'unsafe-inline'">
<style>html,body,iframe{margin:0;padding:0;border:0;width:100%;height:100%;overflow:hidden}</style>
</head><body><iframe src="${url}" title="Shortcuts"></iframe>
<script>const vs = acquireVsCodeApi(), f = document.querySelector('iframe');
f.onload = () => f.focus(); addEventListener('focus', () => f.focus());
addEventListener('message', (e) => { if (e.data === 'shortcuts:close') vs.postMessage('close'); });</script>
</body></html>`;
}

function register(context) {
  let panel;
  context.subscriptions.push(vscode.commands.registerCommand(COMMAND, () => {
    if (panel) {
      if (panel.active) { panel.dispose(); return; }
      panel.webview.html = html(pageUrl());
      panel.reveal(vscode.ViewColumn.Active);
      return;
    }
    panel = vscode.window.createWebviewPanel('petrosMakris.shortcuts', 'Shortcuts', vscode.ViewColumn.Active,
      { enableScripts: true });
    panel.webview.onDidReceiveMessage((m) => { if (m === 'close' && panel) panel.dispose(); });
    panel.iconPath = new vscode.ThemeIcon('keyboard');
    panel.webview.html = html(pageUrl());
    panel.onDidDispose(() => { panel = undefined; });
  }));
}

module.exports = { register, html, pageUrl, COMMAND };
