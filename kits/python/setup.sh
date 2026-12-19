#!/bin/sh
# Runs once as root when the sandbox is created. $1: URL of a package index, or empty.
set -eu

# Links instead of a changed PATH: they work in every shell and leave the agent's own PATH alone.
for tool in python python3 pip pip3 uv uvx; do
  ln -sf "/opt/python/bin/$tool" /usr/local/bin/
done
version=$(/opt/python/bin/python3 -c 'import sys; print("%d.%d" % sys.version_info[:2])')
ln -sf "/opt/python/bin/python$version" /usr/local/bin/

if [ -n "${1:-}" ]; then
  printf '[global]\nindex-url = %s\n' "$1" > /etc/pip.conf
  mkdir -p /etc/uv
  printf '[[index]]\nurl = "%s"\ndefault = true\n' "$1" > /etc/uv/uv.toml
fi
