# sbx (Docker Sandboxes) as a backend: findings and architecture proposal

As of 2026-12-17, verified on a Mac with sbx v0.57.0.

> **Note:** This is the research log. Section 6 (filter proxy in the web UI) is outdated: the MCP filter is now
> provided by the IntelliJ plugin as `idea-safe`.
> The current architecture is described in the [main README](../README.md).

## 1. Installing and running without admin rights

- Install: `brew trust docker/tap && brew install --cask docker/tap/sbx`.
  The cask only unpacks a DMG into `/opt/homebrew/Caskroom` and links the binary. No `.pkg`, no sudo, no privileged helper.
- The daemon (`sandboxd`) runs as a regular user process (`sbx daemon start`); socket and logs live under
  `~/Library/Application Support/com.docker.sandboxes/sandboxes/sandboxd/`. No LaunchAgent was created.
- Virtualization: one microVM per sandbox via the Hypervisor framework (`kern.hv_support`), independent of Docker Desktop and Colima.
- No pf or firewall rules: the VM's outbound traffic goes through a proxy in the daemon on the host.
- Requirement: `sbx login` (Docker OAuth in the browser). Without it, `mcp`, `run` and others don't work.
- Then once: `sbx policy init balanced` (default deny with a base allowlist).
- Telemetry goes to Docker by default; turn it off with `sbx settings set telemetry.disabled true && sbx daemon restart`.
- Homebrew must be owned by your user (`/opt/homebrew` owned by you), otherwise installing needs admin rights.

### Windows: `sbx` not found right after installing

After `winget install -h Docker.sbx`, the PowerShell window you installed from may report that `sbx` is not
recognized, and running `winget install` again only says the package is already installed. The install worked: sbx is
installed per user (`%LOCALAPPDATA%\DockerSandboxes\bin\sbx.exe`) and adds that folder to your **user** PATH, but
an open window doesn't pick up the change. This is more likely in a PowerShell started as administrator.

Fix: open a new, normal PowerShell window (not as administrator) and run `sbx login` there. Or reload PATH in the
current window:

```powershell
$env:Path = [Environment]::GetEnvironmentVariable("Path","User") + ";" + [Environment]::GetEnvironmentVariable("Path","Machine")
```

## 2. Secrets

- Built-in services: `sbx secret set anthropic|openai|github|google|mistral|...` (stored in the macOS keychain).
- Custom services: `sbx secret set-custom --host api.example.com --env API_KEY --value-stdin [--header X-Custom-Key] [--sandbox NAME]`.
  The sandbox only sees a placeholder in `API_KEY`; the host proxy replaces it in the header after the request leaves the VM.
- Sources can also be 1Password (`--ref op://...`) or AWS Secrets Manager.
- Secrets are only sent to HTTPS targets (plain HTTP only with the setting `secret.allowPlaintextHTTP`).
- So sbx itself meets the requirement "secrets never inside the agent container".

## 3. Network policy

- `sbx policy allow|deny|rm network <host[:port]>`, `sbx policy ls`, `sbx policy log` (blocked requests),
  `sbx policy approval` (pending approval requests), `sbx policy check`.
- Deny wins over allow. Rules apply globally or per sandbox.
- The host's loopback is blocked from the sandbox by default; allow it only selectively via `localhost:<port>`.

## 4. IntelliJ MCP

- IntelliJ 2026.3.1 listens on `127.0.0.1:64342` with `/sse` and Streamable HTTP at `/stream`, **without authentication**.
- sbx connects MCP servers through a gateway on the host: `sbx mcp add idea --url http://127.0.0.1:64342/stream --skip-ssrf-check`
  (a loopback target needs `--skip-ssrf-check`), selectable per sandbox with `--static-mcp idea`.
- sbx itself does **not filter per tool** (only through paid org governance policies). IntelliJ offers, among others,
  `execute_terminal_command`, `execute_run_configuration` and `execute_sql_query`, which would give the agent access to the host.
- **Live test (2026-12-17, sandbox `idea-test`, Claude agent):** `sbx mcp add idea --url http://127.0.0.1:64342/stream --skip-ssrf-check`,
  `sbx create --name idea-test --static-mcp idea claude <project>`. Inside the sandbox, `~/.claude.json` only shows
  `http://mcp-gateway.docker.internal/mcp`; `tools/list` through it returns **all 90 IntelliJ tools**, including `execute_terminal_command`.
  Direct access to `127.0.0.1:64342` fails and `host.docker.internal:64342` returns 403, so only the gateway path is open.
  `GH_TOKEN` inside the sandbox is a placeholder (`gho_sbxproxy…`), not a real token.
- Besides terminal, run configurations and SQL, everything that runs code on the host must be blocked too:
  `build_project` (Gradle/Maven scripts can be edited by the agent), `execute_tool`, `coverage_run_configuration`,
  `*_inspection_kts*` (compiles Kotlin scripts), `xdebug_*`/`jvm_debug_*` (expression evaluation), database tools,
  `get_chrome_connect_cli`/`prepare_chrome_auto_connect`. An **allowlist** is therefore better than a blocklist.
- Solution: a small filtering MCP proxy in the web UI backend (Streamable HTTP) that forwards to IntelliJ and removes
  blocked tools from `tools/list` and rejects them in `tools/call`. sbx then registers this proxy instead of IntelliJ directly.

## 5. Machine-readable interfaces for the web UI

- JSON output: `sbx ls --json`, `sbx diagnose --json`, `sbx inspect`, approvals as JSON/YAML.
- Interactive prompts and approvals: `--no-input` keeps commands from hanging.
- Declarative (experimental): `sbx env` with `sbxenv.yaml` (create/plan/run/rm).
- The daemon speaks HTTP over its Unix socket (e.g. `/daemon/health`, `/daemon/settings`), but that is undocumented, so use the CLI only.

## 6. Web UI architecture proposal

```
Browser ──http://127.0.0.1:<port>?token=…──▶ Node server (npx, user process)
                                              ├─ SandboxBackend (interface)
                                              │    ├─ SbxBackend      → calls `sbx … --json --no-input`
                                              │    └─ AgentboxBackend → fallback (agentbox/Colima)
                                              ├─ MCP filter proxy → IntelliJ 127.0.0.1:64342/stream
                                              └─ Terminal (WebSocket + node-pty → `sbx run` / `sbx exec`)
```

- **Start:** `npx <package>` starts a Node server on `127.0.0.1` only, generates a random token and opens the browser. No service, no sudo.
- **Backend interface** with the operations `listSandboxes`, `create(agent, projectDir)`, `start/stop/remove`, `attachTerminal`,
  `listSecrets/setSecret/removeSecret` (values are write-only, never read back), `listRules/allow/deny/remove`, `blockedLog`, `approvals`.
  `SbxBackend` implements them with `execFile('sbx', [...])` (no shell string, no injection).
- **Pages:** sandboxes (list, start/stop, terminal in the browser), projects (folder picker, home directory blocked),
  secrets, network (rules, log of blocked requests, approvals), IntelliJ (tool allowlist for the filter proxy).
- **UI security:** token required, Host header and Origin checks (against DNS rebinding), no secret values in the frontend.

## Open points

1. ~~`sbx login`, `sbx policy init balanced`~~ done (2026-12-17).
2. Build the filter proxy and verify it against the sandbox `idea-test`.
3. Licensing: the docs don't say whether local use requires a specific Docker subscription.

## 7. Implementation in the web UI (2026-12-17)

`web-ui/src/backend/sbx.ts` implements `SandboxBackend` on top of the sbx CLI (`execFile`, `--json`, `--no-input`,
secret values via stdin only). Start: `npm start -- --backend sbx`.

- Sandboxes: `id` = sbx name. Create with `sbx create --static-mcp idea|none`, start with `sbx run --detach --name`, stop, `rm --force`.
  Project folders only below `~`, never `~` itself.
- Secrets: known services (`github`, `anthropic`, …) without hosts → `sbx secret set`; otherwise the name is used as an
  environment variable (e.g. `NEXUS_TOKEN`) with hosts → `sbx secret set-custom`. Values need at least 8 characters.
- Domains: all global allow rules; the ~190 sbx default entries are `builtin` and cannot be deleted. Notes are kept in memory only.
- Network log: `sbx policy log` (aggregated per host, so the method is only CONNECT/DNS, with the count in the path field).
- IntelliJ MCP: on/off registers or removes `idea`; applies to newly created sandboxes. Tool groups → 501 until the plugin filters.
- Tested against real sbx: info, list, create/start/stop/delete, secrets (service and custom), domains, log, MCP on/off.
