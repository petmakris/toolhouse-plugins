#!/usr/bin/env bash
# Build the Petros Makris VS Code extension into a single .vsix file.
#
# - Copies the markdown preview CSS files from markdown-themes/ into
#   dist/markdown-themes/ so they ship inside the .vsix, each followed by the
#   code theme (code-theme/code.css + markdown-themes/code-theme-map.css).
# - Copies code-theme/code-theme.json to dist/, where the editor colour theme includes it.
# - Runs vsce via npx (no global install required).
# - Output overwrites petros-makris-vscode.vsix in place; that file is
#   gitignored, so install.sh builds it on a fresh checkout (needs Node).

set -euo pipefail

cd "$(cd "$(dirname "$0")" && pwd)"

CSS_SRC_DIR="$(pwd)/markdown-themes"
DIST_CSS_DIR="dist/markdown-themes"

rm -rf dist
mkdir -p "$DIST_CSS_DIR"

# Copy only the theme CSS files (not intellij-active.css symlink, not READMEs).
THEMES=(
  dracula-mono
  rosepine-mono
  neon-mono
  slate-light
  slate-dark
)
# Each theme ships with the code theme after it: the vendored @petmakris/code-theme
# (code-theme/code.css, version in code-theme/VERSION) and markdown-themes/code-theme-map.css,
# which makes every code block black and binds the preview's highlight.js classes to its variables.
for t in "${THEMES[@]}"; do
  cat "$CSS_SRC_DIR/$t.css" code-theme/code.css "$CSS_SRC_DIR/code-theme-map.css" > "$DIST_CSS_DIR/$t.css"
done

# The editor colour theme (themes/Petros-Makris-color-theme.json) includes ../dist/code-theme.json:
# its code colours are the vendored @petmakris/code-theme's, and the theme file holds only the window's colours.
cp code-theme/code-theme.json dist/code-theme.json

# Seed the slot that contributes.markdown.previewStyles points at.
# Empty is fine — extension activation overwrites it from persisted state.
: > "$DIST_CSS_DIR/active.css"

npx --yes @vscode/vsce package --out ./petros-makris-vscode.vsix --skip-license

echo
echo "Built: $(pwd)/petros-makris-vscode.vsix"
