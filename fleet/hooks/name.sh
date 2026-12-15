#!/bin/sh
# UserPromptSubmit: hand Claude Code the name `fleet name` set, ask an unnamed interactive session to name itself, and
# point the `fleet` command at this plugin after an update (fleet_name.py). FLEET_NO_NAME=1 turns off the naming only.
# Never fails a prompt: always exit 0.
python3 "$(dirname "$0")/../fleet_name.py" 2>/dev/null
exit 0
