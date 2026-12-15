#!/bin/sh
# Diagnose a pages plugin install.
#
# POSIX sh on purpose: this script exists to report that python3 is missing,
# so it cannot be written in Python, and it must not need jq. It reports and
# prescribes; it never installs, symlinks, or edits PATH.
#
# Exit: 0 when every required check passes, 1 otherwise.

failures=0

ok()   { printf 'ok    %s\n' "$1"; }
fail() { printf 'FAIL  %s\n' "$1"; failures=$((failures + 1)); }
fix()  { printf '        %s\n' "$1"; }
info() { printf 'info  %s\n' "$1"; }

printf 'pages doctor\n'
printf 'pages is a plugin of the toolhouse marketplace.\n\n'

# --- interpreter -----------------------------------------------------------
if command -v python3 >/dev/null 2>&1; then
  version="$(python3 --version 2>&1 | tr -d '\n')"
  where="$(command -v python3)"
  major="$(python3 --version 2>&1 | sed -n 's/[^0-9]*\([0-9][0-9]*\)\.\([0-9][0-9]*\).*/\1/p')"
  minor="$(python3 --version 2>&1 | sed -n 's/[^0-9]*\([0-9][0-9]*\)\.\([0-9][0-9]*\).*/\2/p')"
  # An unparseable version is a distinct failure from an old-but-valid one:
  # do not let it fall through and be reported as merely "older than 3.9".
  if [ -z "$major" ] || [ -z "$minor" ]; then
    fail "python3 — could not parse a version number from: $version ($where)"
    fix "Confirm this is really python3 by running: $where --version"
  elif [ "$major" -gt 3 ] || { [ "$major" -eq 3 ] && [ "$minor" -ge 9 ]; }; then
    ok "python3 — $version ($where)"
  else
    fail "python3 — $version is older than the required 3.9 ($where)"
    fix "macOS:  brew install python"
    fix "Linux:  install a newer python3 with your package manager"
  fi
else
  # --- the shim trap -------------------------------------------------------
  # python3 is not on the PATH we were handed, which is the PATH a hook sees.
  # Before prescribing an install, ask whether the user's LOGIN shell can find
  # one: a pyenv/asdf/conda shim added by .zshrc is invisible to a
  # non-interactive shell, so `python3 --version` works when they type it and
  # fails inside a hook. Telling that user to install Python is the wrong
  # remedy — they already have it. So the situation is settled FIRST, and
  # exactly one FAIL is printed for the one fault.
  #
  # Resolvable is not the same as runnable: macOS ships /usr/bin/python3 as an
  # Xcode Command Line Tools placeholder that `command -v` finds whether or not
  # its license has been accepted. Unaccepted, invoking it fails or pops a GUI
  # installer prompt — so we execute it non-interactively with all output and
  # stdin discarded, and treat a non-zero exit as "resolvable but not
  # functional" rather than something safe to symlink.
  #
  # </dev/null on BOTH calls: sourcing a login profile runs the user's own
  # .bash_profile, and one containing a bare `read` blocks forever on an
  # inherited terminal. And this runs only here, inside the failure branch —
  # a healthy machine never has its login profile sourced by the doctor.
  login_python=""
  if command -v bash >/dev/null 2>&1; then
    login_python="$(bash -lc 'command -v python3' </dev/null 2>/dev/null)"
  fi
  if [ -z "$login_python" ]; then
    fail "python3 — not found on PATH"
    fix "macOS:  xcode-select --install     (or: brew install python)"
    fix "Linux:  install python3 with your distribution's package manager"
    fix "Nothing needs pip: this plugin uses the standard library only."
  elif bash -lc 'python3 --version' </dev/null >/dev/null 2>&1; then
    fail "python3 — found by your login shell but NOT by a non-interactive shell"
    fix "Your shell finds it at: $login_python"
    fix "Hooks run under a non-interactive shell, which does not read your rc file."
    fix "Expose it to non-interactive shells, e.g. link it onto the default PATH:"
    fix "  sudo ln -s \"$login_python\" /usr/local/bin/python3"
    fix "Nothing needs installing: you already have a working python3."
  else
    fail "python3 — resolves to $login_python in your login shell, but that binary does not run"
    fix "This is often the macOS Xcode Command Line Tools placeholder before its"
    fix "license is accepted, or a broken pyenv/asdf shim. Do not symlink it —"
    fix "the target does not work. Install a real python3 instead:"
    fix "macOS:  xcode-select --install     (or: brew install python)"
    fix "Linux:  install python3 with your distribution's package manager"
  fi
fi

# --- other tools -----------------------------------------------------------
for tool in bash curl; do
  if command -v "$tool" >/dev/null 2>&1; then
    ok "$tool — $(command -v "$tool")"
  else
    fail "$tool — not found on PATH"
    fix "Install $tool with your system's package manager."
  fi
done

# --- uv and the webcompanion package ----------------------------------------
# Every skill reaches the webcompanion daemon only through the webcompanion
# Python package, run under uv (`uv run --with 'webcompanion>=1.16.1'`, or a
# PEP 723 header in the script). Without uv no skill that pushes can start.
WC_PACKAGE='webcompanion>=1.16.1'
if command -v uv >/dev/null 2>&1; then
  ok "uv — $(uv --version 2>&1 | tr -d '\n') ($(command -v uv))"
  if uv run -q --no-project --with "$WC_PACKAGE" python -c 'from webcompanion import api' >/dev/null 2>&1; then
    ok "uv run — starts a script with the daemon's Python package"
  else
    fail "uv run — could not start a script with the daemon's Python package"
    fix "Check the network, then try: uv run --no-project --with '$WC_PACKAGE' python -c 'from webcompanion import api'"
  fi
else
  fail "uv — not found on PATH; every skill that talks to the daemon runs under uv"
  fix "macOS:  brew install uv"
  fix "Linux:  curl -LsSf https://astral.sh/uv/install.sh | sh"
fi

# --- flowchart layout --------------------------------------------------------
# node runs the ELK layout engine behind the flowchart layout switcher
# (elk_layout.py). Its absence degrades rather than fails: a flowchart block
# still renders on the older grid layout, it just ships no layout control —
# so this reports info, not FAIL.
if command -v node >/dev/null 2>&1; then
  ok "node — $(node --version 2>&1) ($(command -v node))"
else
  info "node — not found on PATH; kind: \"flowchart\" blocks fall back to the simpler grid layout and ship no layout control"
  fix "macOS:  brew install node"
  fix "Linux:  install node with your distribution's package manager"
fi

# --- leftovers from per-skill servers --------------------------------------
# Every skill used to run a server of its own and record it in
# ~/.claude/<skill>/server.json. None does now: they all push to the
# webcompanion daemon, checked below. A server.json still on disk is debris
# from before that move — reported for removal rather than probed, because
# nothing will ever answer on its port again.
for skill in annotate walkthrough interactive-review deck dataflow; do
  dir="$HOME/.claude/$skill"
  [ -f "$dir/server.json" ] || continue
  info "$skill — leftover server.json from before the daemon cutover"
  fix "Safe to delete: rm \"$dir/server.json\" \"$dir/server.pid\""
done

# --- webcompanion -----------------------------------------------------------
# REQUIRED: the skills that open a page ship no server of their own. The daemon
# is a separate package (github.com/petmakris/webcompanion) that no
# `/plugin install` or `/plugin update` touches, so it is installed once by
# hand. `webcompanion doctor` checks it (config, service, port, health, log)
# and exits 1 on a fault; its report is printed only then, log lines included.
if command -v webcompanion >/dev/null 2>&1; then
  where="$(command -v webcompanion)"
  version="$(webcompanion --version 2>&1 | tr -d '\n')"
  if report="$(webcompanion doctor 2>&1)"; then
    ok "webcompanion — $version, its own doctor finds no fault ($where)"
  else
    printf '\nwebcompanion doctor\n'
    printf '%s\n' "$report" | sed -e 's/^/  /'
    fail "webcompanion — $version, its own doctor reports a fault, above ($where)"
    fix "Service not installed or not running: webcompanion install-service"
    fix "Older than this plugin expects:      uv tool upgrade webcompanion"
  fi
else
  fail "webcompanion — not installed; annotate cannot run without it"
  fix "Install it: uv tool install webcompanion && webcompanion install-service"
fi

# --- the plugin's settings ----------------------------------------------------
# Each setting the plugin declares (userConfig in .claude-plugin/plugin.json), the
# value in use and where it came from: default, saved (/config or the admin page)
# or variable (the settings bridge's variable, already set). The check is the
# public package claude-plugin-settings, run by uv; without uv, or when uv cannot
# fetch it, the settings are said to be unchecked and nothing fails for it.
printf '\nsettings\n'
if command -v uv >/dev/null 2>&1; then
  root="$(cd "$(dirname "$0")/../.." && pwd)"
  report="$(uv tool run -q claude-plugin-settings check "$root" 2>&1)"; status=$?
  # Its last line (ok, or the fault count) is said by the ok or FAIL line below. Any other last line is a check that
  # did not run: its own reason starts with its name, anything else is uv's.
  case "$status:$(printf '%s\n' "$report" | sed -n '$p')" in
    0:*)
      printf '%s\n' "$report" | sed -e '$d' -e 's/^/  /'
      ok "settings — every value is valid" ;;
    *" fault(s)")
      printf '%s\n' "$report" | sed -e '$d' -e 's/^/  /'
      fail "settings — a value above is marked FAULT"
      fix "Change it in /config (search for the setting's title) or on the admin page." ;;
    *:check_settings:*)
      printf '%s\n' "$report" | sed -e 's/^/  /'
      fail "settings — could not be checked, for the reason above"
      fix "A settings.json that is not valid JSON is the usual one: mend the file it names." ;;
    *)
      printf '%s\n' "$report" | sed -e 's/^/  /'
      info "settings — not checked: uv could not start claude-plugin-settings, for the reason above"
      fix "With a network, try: uvx claude-plugin-settings check '$root'" ;;
  esac
else
  info "settings — not checked: the check runs under uv, which is missing"
  fix "/config shows each setting and its value."
fi

printf '\n'
if [ "$failures" -eq 0 ]; then
  printf 'All checks passed.\n'
  exit 0
fi
printf '%s check(s) failed. Fix the lines marked FAIL above, then run this again.\n' "$failures"
printf 'This tool only reports — it never installs or changes anything.\n'
exit 1
