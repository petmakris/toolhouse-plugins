#!/bin/sh
# UserPromptSubmit: hand Claude Code the name `sessions name` set, ask an unnamed interactive session to name itself, and
# point the `sessions` command at this plugin after an update (sessions_name.py). SESSIONS_NO_NAME=1 turns off the naming only.
# Never fails a prompt: always exit 0.
python3 "$(dirname "$0")/../sessions_name.py" 2>/dev/null
exit 0
