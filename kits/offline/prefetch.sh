#!/bin/sh
# Runs once as the agent user when the sandbox is created. $1: auto or none.
# Downloads what the project's lock and build files need, using whichever tools the sandbox has, and then switches
# those tools to offline mode for the agent. A failed download is reported but does not stop the sandbox from starting.
set -u

mode=${1:-auto}
ws=${WORKSPACE_DIR:-}
log() { echo "offline kit: $*" >&2; }
step() {
  log "$*"
  "$@" || { log "failed: $*"; failed=$((failed + 1)); }
}
have() { command -v "$1" >/dev/null 2>&1; }
failed=0

# Java does not read HTTPS_PROXY, so pass it on to Maven and Gradle.
proxy=${HTTPS_PROXY:-${https_proxy:-}}
if [ -n "$proxy" ]; then
  hostport=${proxy#*://}
  hostport=${hostport%%/*}
  hostport=${hostport##*@}
  jopts="-Dhttps.proxyHost=${hostport%:*} -Dhttps.proxyPort=${hostport##*:} -Dhttp.proxyHost=${hostport%:*} -Dhttp.proxyPort=${hostport##*:}"
  export MAVEN_OPTS="${MAVEN_OPTS:-} $jopts" GRADLE_OPTS="${GRADLE_OPTS:-} $jopts"
fi

if [ "$mode" = auto ] && [ -n "$ws" ] && [ -d "$ws" ]; then
  cd "$ws"
  # JavaScript: the lock file decides the tool. This writes node_modules into the project, as the agent would.
  if [ -f pnpm-lock.yaml ] && have pnpm; then step pnpm install --frozen-lockfile
  elif [ -f yarn.lock ] && have yarn; then step yarn install --frozen-lockfile
  elif [ -f package-lock.json ] && have npm; then step npm ci --no-audit --no-fund
  elif [ -f package.json ] && have npm; then step npm install --no-audit --no-fund
  fi
  # Python: wheels into a local folder that pip uses from then on.
  if have uv && [ -f uv.lock ]; then step uv sync --frozen
  elif have python3 && python3 -m pip --version >/dev/null 2>&1; then
    for req in requirements*.txt; do
      [ -f "$req" ] && step python3 -m pip download --quiet -d "$HOME/.cache/offline-wheels" -r "$req"
    done
  fi
  # Maven and Gradle: prefer the project's wrapper.
  if [ -f pom.xml ]; then
    if [ -x ./mvnw ]; then step ./mvnw -B -q dependency:go-offline
    elif have mvn; then step mvn -B -q dependency:go-offline
    fi
  fi
  if [ -f build.gradle ] || [ -f build.gradle.kts ]; then
    if [ -x ./gradlew ]; then step ./gradlew --no-daemon -q assemble testClasses
    elif have gradle; then step gradle --no-daemon -q assemble testClasses
    fi
  fi
  if [ -f go.mod ] && have go; then step go mod download; fi
  if [ -f Cargo.toml ] && have cargo; then step cargo fetch; fi
fi

# Offline mode for the agent. Each tool then fails fast instead of waiting for a blocked registry.
mkdir -p "$HOME/.cache/offline-wheels" "$HOME/.config/pip" "$HOME/.m2" "$HOME/.gradle/init.d" "$HOME/.cargo"
grep -qs '^offline=' "$HOME/.npmrc" || echo 'offline=true' >> "$HOME/.npmrc"
[ -f "$HOME/.config/pip/pip.conf" ] || printf '[global]\nno-index = true\nfind-links = %s\n' "$HOME/.cache/offline-wheels" > "$HOME/.config/pip/pip.conf"
[ -f "$HOME/.m2/settings.xml" ] || printf '<settings>\n  <offline>true</offline>\n</settings>\n' > "$HOME/.m2/settings.xml"
echo 'gradle.startParameter.offline = true' > "$HOME/.gradle/init.d/offline-kit.gradle"
grep -qs '^\[net\]' "$HOME/.cargo/config.toml" || printf '\n[net]\noffline = true\n' >> "$HOME/.cargo/config.toml"
if have go; then go env -w GOPROXY=off; fi

if [ "$failed" -gt 0 ]; then
  log "$failed download(s) failed; the agent will miss those dependencies"
else
  log "done"
fi
