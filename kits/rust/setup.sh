#!/bin/sh
# Runs once as root when the sandbox is created. $1: URL of a sparse Cargo registry, or empty.
set -eu

# Links instead of a changed PATH: they work in every shell and leave the agent's own PATH alone.
for tool in /opt/rust/bin/*; do
  ln -sf "$tool" /usr/local/bin/
done

# Rust needs a C compiler to link programs.
if ! command -v cc >/dev/null; then
  export DEBIAN_FRONTEND=noninteractive
  apt-get update -q
  apt-get install -qy --no-install-recommends gcc libc6-dev pkg-config
  rm -rf /var/lib/apt/lists/*
fi

# Cargo reads this file for every project below /, so a project's own config still wins.
if [ -n "${1:-}" ]; then
  mkdir -p /.cargo
  cat > /.cargo/config.toml <<TOML
[source.crates-io]
replace-with = "mirror"

[source.mirror]
registry = "sparse+$1"
TOML
fi
