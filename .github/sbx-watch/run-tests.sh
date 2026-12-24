#!/usr/bin/env bash
# Runs the plugin and web UI builds and tests from CI, for the sbx update agent.
# Prints only the end of the output, so the agent's context stays small.
set -uo pipefail
cd "$(dirname "$0")/../.."

status=0
log="$(mktemp)"

echo "== intellij-plugin: ./gradlew test buildPlugin"
if (cd intellij-plugin && ./gradlew test buildPlugin -PlocalIdePath= --console=plain) > "$log" 2>&1; then
  echo "passed"
else
  status=1
  echo "FAILED, last lines:"
  tail -n 80 "$log"
  echo "(test reports: intellij-plugin/build/reports/tests/test/)"
fi

echo "== web-ui: npm ci, build, test"
if (cd web-ui && npm ci --no-audit --no-fund && npm run build && npm test) > "$log" 2>&1; then
  echo "passed"
else
  status=1
  echo "FAILED, last lines:"
  tail -n 80 "$log"
fi

rm -f "$log"
exit "$status"
