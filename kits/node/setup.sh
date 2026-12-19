#!/bin/sh
# Runs once as root when the sandbox is created. $1: URL of an npm registry, or empty.
set -eu

# Links instead of a changed PATH: they work in every shell and leave the agent's own PATH alone.
for tool in /opt/node/bin/*; do
  ln -sf "$tool" /usr/local/bin/
done

# Node.js 26 needs this library. Use the kit's copy only if the sandbox has none.
if [ -f /opt/node/lib/libatomic.so.1 ] && ! ldconfig -p | grep -q 'libatomic\.so\.1'; then
  mkdir -p /usr/local/lib
  ln -s /opt/node/lib/libatomic.so.1 /usr/local/lib/
  ldconfig
fi

# The lowest-priority npm config, so a project's .npmrc still wins.
if [ -n "${1:-}" ]; then
  printf 'registry=%s\n' "$1" > /opt/node/lib/node_modules/npm/npmrc
fi
