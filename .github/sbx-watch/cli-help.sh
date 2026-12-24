#!/usr/bin/env bash
# Writes the help text of every sbx command into one file, so two sbx versions
# can be compared with a plain diff. Only runs "--help" (and "version"): no
# login, no daemon, no sandbox needed.
#
#   cli-help.sh <path-to-sbx> <output-file>
#
# Fails if it finds suspiciously few commands: then the layout of the help text has
# probably changed, and an almost empty diff would look like "nothing changed".
set -euo pipefail

sbx="$1"
out="$2"
max_depth=3
min_pages="${MIN_HELP_PAGES:-60}" # sbx 0.57.0 has 116
: > "$out"

# Subcommands from a help text: the first word of each line in the
# "Commands:" block, up to the next blank line. sbx groups its top-level commands, so
# there are several: "Sandbox Commands:", "Management Commands:", "Available Commands:".
subcommands() {
  awk '
    /^([A-Z][A-Za-z]* )*Commands:/ { in_block = 1; next }
    in_block && /^[[:space:]]*$/ { in_block = 0 }
    in_block && /^[[:space:]]+[a-z]/ { print $1 }
  ' | grep -vxE 'help|completion' || true
}

walk() {
  local depth="$1"; shift
  local text
  text="$(NO_COLOR=1 timeout 20 "$sbx" "$@" --help 2>&1 || true)"
  {
    printf '\n===== sbx%s --help =====\n' "${*:+ $*}"
    printf '%s\n' "$text"
  } >> "$out"
  if (( depth < max_depth )); then
    local sub
    for sub in $(printf '%s\n' "$text" | subcommands); do
      walk $((depth + 1)) "$@" "$sub"
    done
  fi
}

{
  printf '===== sbx version =====\n'
  # The version line differs between any two versions, so it is kept short.
  NO_COLOR=1 timeout 20 "$sbx" version 2>&1 | head -5 || true
} >> "$out"
walk 0

pages="$(grep -c '^===== sbx.* --help =====$' "$out" || true)"
echo "$pages help pages written to $out"
if (( pages < min_pages )); then
  echo "::error::Only $pages sbx help pages found, expected at least $min_pages. Did the layout of the help text change? See subcommands() in cli-help.sh."
  exit 1
fi
