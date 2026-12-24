#!/bin/sh
# Runs once as root when the sandbox is created. Claude Code reads custom themes only from the agent's home folder.
set -eu
[ -f /opt/agent-look/theme.json ] || exit 0
install -d -o agent -g agent /home/agent/.claude /home/agent/.claude/themes
install -o agent -g agent -m 0644 /opt/agent-look/theme.json /home/agent/.claude/themes/agent-look.json
