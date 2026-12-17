# Codex and OpenCode in sbx: test results

As of 2026-12-17, verified on a Mac with sbx v0.57.0 and the `balanced` policy.
Tested with throwaway sandboxes on empty folders under `~/agent-sandbox/workspaces/`, a
**dummy key** (`sk-proj-…CANARY`, set per sandbox) and `--static-mcp idea-safe`.
The sandboxes, test secrets and folders were removed afterwards.

## Summary

| | Codex | OpenCode |
| --- | --- | --- |
| Kit / version | `docker.io/sbx/codex`, codex-cli 0.177.4 | `docker.io/sbx/opencode`, opencode v2.6.1 |
| Runs in sbx | yes, the TUI goes straight to the prompt (no login dialog with an API key) | yes |
| Access | OpenAI API key (`sbx secret set openai`) **or** ChatGPT login (`sbx secret set openai --oauth`, global only) | API key per provider: OpenAI, Anthropic, Google, Groq, OpenRouter, xAI |
| Real key inside the container | no, only `proxy-managed` | no, only `proxy-managed` |
| Key reaches the provider | yes (OpenAI reports `sk-proj-…NARY`, also over WebSocket) | yes for OpenAI |
| `idea-safe` | connected, only allowed tools, filter works | connected, only allowed tools, filter works |
| Extra domains needed | none (all included in `balanced`) | none for OpenAI/Anthropic |

Both agents are usable in sbx. One limitation for **OpenCode with Claude models**: outside sbx, OpenCode can use a
Claude subscription through its *Claude Agent* provider. Inside sbx that path is not available out of the box, so the
clean option there is an Anthropic API key (details in "Claude subscription in OpenCode" below).

## Secrets: canary test

- `printf %s "$KEY" | sbx secret set openai --sandbox NAME` (value via stdin; `secret set` has no `--value-stdin`).
  Sandbox-scoped secrets disappear automatically with `sbx rm`.
- Inside the container: `OPENAI_API_KEY=proxy-managed`. A full-text search for the dummy key across the whole file system: no match.
  No `~/.codex/auth.json`, no `~/.local/share/opencode/auth.json`.
- `curl https://api.openai.com/v1/models -H "Authorization: Bearer $OPENAI_API_KEY"` from the sandbox →
  OpenAI answers "Incorrect API key provided: sk-proj-…NARY". So the proxy replaces the placeholder on the host.
- sbx gives OpenCode placeholders for **all** known providers (`ANTHROPIC_API_KEY`, `OPENAI_API_KEY`,
  `GOOGLE_GENERATIVE_AI_API_KEY`, `GROQ_API_KEY`, `OPENROUTER_API_KEY`, `XAI_API_KEY`, `GITHUB_TOKEN`),
  even when no secret is stored for them. `opencode auth list` shows them as "environment".

## Codex in detail

- `sbx run --name …` starts the TUI without a login prompt when an OpenAI secret exists (`sbx inspect` shows `Auth mode: api_key · openai`).
- `codex exec` (non-interactive), however, reports "Not logged in". Workaround: `CODEX_API_KEY=$OPENAI_API_KEY codex exec …`;
  the proxy replaces the placeholder. This matters if a UI ever starts Codex non-interactively.
- Without a secret, Codex starts logged out. According to sbx, `codex login` (device code) works inside the sandbox, but the token
  then lives **inside the container** and only applies to that sandbox. An API key or `--oauth` on the host is the better choice.
- sbx configures Codex with `approval_policy = "never"` and `sandbox_mode = "danger-full-access"`. That is intended:
  the microVM is the boundary, and Codex' own sandbox would be redundant.
- Domains: `api.openai.com`, `chatgpt.com` (model list at `/backend-api/codex/models`, even with an API key),
  `ab.chatgpt.com` (telemetry), `github.com`/`api.github.com`/`raw.githubusercontent.com` (update and release checks).
- On start, Codex offers a **self-update** via `curl https://chatgpt.com/codex/install.sh | sh`. Harmless in the sandbox
  (it only affects the VM), but image updates should go through sbx (`--pull`), not through the agent.

## OpenCode in detail

- `opencode run -m openai/<model> "…"` reaches OpenAI with the injected key.
- `opencode run -m anthropic/claude-haiku-4-5 "…"` → "invalid x-api-key". In this setup the global `anthropic` secret is an
  **OAuth login** (Claude subscription). sbx passes that only to its Claude Code kit; for OpenCode, `api.anthropic.com` goes
  through without injection (`sbx policy log`: `forward-bypass`). See the next section for what that means.
- Domains: `models.opencode.ai` (model catalog), `openrouter.ai` (queried at start, even without a key), plus the provider.
- `opencode mcp list` shows "No MCP servers configured", even though the gateway is in `~/.config/opencode/opencode.json` and
  the log says it is connected (`mcp connected server=mcp-gateway tools=20`). A display bug in the CLI, not a functional problem.

## Claude subscription in OpenCode (corrected 2026-12-18)

The first version of this note said "OpenCode cannot use a Claude subscription". That was too broad. What holds:

- **OpenCode itself can.** Its [Claude Agent provider](https://opencode.ai/docs/claude-agent/) runs Claude Code on the same
  machine and lets it make the model calls; the login is Claude Code's own (`claude auth login`), and a subscription
  covers the usage. OpenCode supplies its own tools and permissions. This is the sanctioned route.
- **What does not work any more** is logging OpenCode directly into Claude Pro/Max: OpenCode removed its built-in Anthropic
  OAuth login in 1.3.0 (March 2026), and Anthropic's terms don't allow subscription tokens in third-party clients.
  Community plugins that restore it run against those terms; not an option for company use.
- **In sbx** the Claude Agent route is missing two pieces: the `opencode` kit contains no Claude Code (`which claude` finds
  nothing), and sbx gives the Anthropic OAuth login only to sandboxes created with the `claude` kit
  (`sbx inspect`: `Auth mode: oauth · anthropic`, with a placeholder `~/.claude/.credentials.json`). An `opencode` sandbox
  shows `Auth mode: none` for Anthropic, and the proxy passes `api.anthropic.com` through without injection.
- **Possible workaround, not tested:** install Claude Code inside the OpenCode sandbox and run `claude auth login` there.
  Then the subscription token lives **inside the container** (same trade-off as `codex login`): it survives only in that
  sandbox, and the agent can read it. That breaks the "no real credentials in the sandbox" rule, so it is not recommended.
  A custom kit combining OpenCode and Claude Code, where sbx injects the login, would be cleaner, but whether sbx does that
  for a non-`claude` kit is unverified.

Recommendation: in sbx, use OpenCode with an Anthropic API key (or OpenAI), and use the subscription with the `claude` agent.

## IntelliJ MCP `idea-safe`

Both kits register the sbx gateway automatically (`mcp-gateway` → `http://mcp-gateway.docker.internal/mcp`, bearer `proxy-managed`).
Checked through the gateway from both sandboxes:

- `tools/list` returns only the allowed tools (search, read, inspections, refactoring, Git status), no terminal, no run configurations.
- `tools/call execute_terminal_command` → `unknown tool`.
- `list_directory_tree` → rejected by the plugin, because the test folder was not open as a project in IntelliJ.
  So mapping sandbox → workspace via `X-SBX-Sandbox-Name` works for Codex and OpenCode too.

## What this means for the plugin and the web UI

Described only, not implemented (the plugin is developed in parallel):

1. **Warn when creating a sandbox without a matching secret.** `sbx create codex|opencode` only warns in the console. The plugin/UI
   should check before creating (`sbx secret ls`) whether `openai` (Codex) or at least one provider key (OpenCode) exists, and
   otherwise point to the secrets page.
2. **Note for OpenCode when `anthropic` is stored only as OAuth:** in sbx the Claude subscription reaches only the `claude` agent;
   OpenCode needs an Anthropic API key there (its Claude Agent provider would need Claude Code logged in inside the sandbox).
3. **Offer ChatGPT login for Codex:** `sbx secret set openai --oauth` opens a browser login and applies globally only.
4. **Secrets per sandbox** are handy for tests and for different customer keys, because they disappear when the sandbox is deleted.
5. Agent-specific guidance in the "how to work with it" panel: non-interactive Codex only with `CODEX_API_KEY=$OPENAI_API_KEY`.
