#!/bin/sh
# Makes "Web Diff Links", the small app that follows webdiff:// links on a Mac, and tells macOS about it. Safe to run again.
set -eu
here=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd -P)
[ "$(uname)" = Darwin ] || { echo "the links need a Mac" >&2; exit 1; }
app="$HOME/Applications/Web Diff Links.app"
new=$(mktemp -d)/"Web Diff Links.app"
osacompile -s -o "$new" -e 'on open location link
	set go to POSIX path of (path to me) & "Contents/Resources/go.py"
	do shell script "/usr/bin/python3 " & quoted form of go & " " & quoted form of link & " >/dev/null 2>&1 &"
end open location'
cp "$here/go.py" "$new/Contents/Resources/go.py"
set -- -c "Add :CFBundleIdentifier string local.web-diff-links" -c "Add :LSUIElement bool true" \
  -c "Add :CFBundleURLTypes array" -c "Add :CFBundleURLTypes:0 dict" -c "Add :CFBundleURLTypes:0:CFBundleURLName string Web diff" \
  -c "Add :CFBundleURLTypes:0:CFBundleURLSchemes array" -c "Add :CFBundleURLTypes:0:CFBundleURLSchemes:0 string webdiff"
/usr/libexec/PlistBuddy "$@" "$new/Contents/Info.plist"
codesign --force --deep -s - "$new" 2>/dev/null
osascript -e 'if application id "local.web-diff-links" is running then tell application id "local.web-diff-links" to quit' 2>/dev/null || true
mkdir -p "$HOME/Applications"
rm -rf "$app"
mv "$new" "$app"
/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister -f "$app"
echo "$app follows webdiff:// links"
