#!/bin/sh
# Runs once as root when the sandbox is created. $1: check command, $2: mutation test command (both may be empty).
set -eu

mkdir -p /etc/quality-gate
# Root owns the configuration, so the agent cannot quietly weaken the check.
printf '%s\n' "$1" > /etc/quality-gate/check
printf '%s\n' "$2" > /etc/quality-gate/mutation
chmod 644 /etc/quality-gate/check /etc/quality-gate/mutation

ln -sf /opt/quality-gate/quality-gate /usr/local/bin/quality-gate
chmod 755 /opt/quality-gate/quality-gate /opt/quality-gate/hooks/pre-commit

# System-wide, so it covers every repository in the sandbox without changing the project's .git folder, which is
# shared with your computer. A repository that sets its own core.hooksPath (husky, lefthook) keeps its hooks.
git config --system core.hooksPath /opt/quality-gate/hooks
