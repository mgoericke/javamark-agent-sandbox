# Agent Sandbox – web UI

The browser counterpart to the [IntelliJ plugin](../intellij-plugin/), for any editor.

A local web UI for sbx sandboxes (Claude Code, Codex, OpenCode). It runs as a regular program under your user,
without a system service and without sudo. It listens on `127.0.0.1` only and requires a token that is
generated fresh on every start.

## Running it

```bash
npm install                     # TypeScript is the only dev dependency
npm start -- --backend sbx      # opens the browser at http://127.0.0.1:7420/#token=…
```

| Option | Meaning |
| --- | --- |
| `--backend mock\|sbx\|agentbox` | `mock` (default) shows sample data, `sbx` works for real, `agentbox` is only a placeholder |
| `--port 7420` | Port on 127.0.0.1 |
| `--no-open` | Don't open the browser automatically |

| Environment variable | Meaning |
| --- | --- |
| `AGENT_SANDBOX_UI_TOKEN` | A fixed token, e.g. for tests |
| `AGENT_SANDBOX_WORKSPACE` | Default folder for repository clones (otherwise `~/agent-sandbox/workspaces`) |
| `AGENT_SANDBOX_TERMINAL` | `ghostty` instead of Terminal.app for "Open in Terminal" |
| `AGENT_SANDBOX_IDE_APP` | IDE app for "Open in IntelliJ" (default `IntelliJ IDEA`) |
| `SBX_BIN` | Path to the sbx binary or its folder. Usually not needed: the UI also looks in the install folders (`/opt/homebrew/bin`, `%LOCALAPPDATA%\DockerSandboxes\bin` on Windows), even if PATH is out of date |

On start, the UI writes its port and token to `~/.config/agent-sandbox/ui.json` (readable only by you) and
deletes the file when it exits.

## Features

- **Sandboxes:** overview, start, stop, remove. For each sandbox, "How to work with it" shows the commands
  for an agent session, a shell and IntelliJ, to copy or to open directly.
- **New sandbox:** from a local folder or a GitHub/GitLab repository, with or without the project's `sbxenv.yaml`. For an
  existing sandbox it shows which changes to the file are not active yet, and can recreate it. Repositories are cloned on the host;
  the target folder is shown and can be changed. The repository list comes from the `gh` or `glab` CLI.
- **Secrets:** global or for one sandbox only. Values go to sbx via stdin and are never read back.
- **Allowed domains** and a **network log** (allow blocked requests with one click).
- **Kits:** choose them for a new sandbox, check what they do, and set which sources are allowed.
- **Environment file:** edit and check a project's `sbxenv.yaml`. Both are described in [docs/kits.md](../docs/kits.md).
- **IntelliJ MCP:** shows whether the plugin's filtered `idea-safe` endpoint is registered, and warns about
  the unfiltered `idea` entry. The plugin manages what is allowed.

<img src="../docs/images/web-ui-sandboxen.jpg" alt="Sandbox overview" width="70%">

## Layout

```
src/cli.ts                 start, token, open the browser
src/server.ts              HTTP server (node:http), REST API under /api, static files
src/backend/types.ts       SandboxBackend interface – the only thing the UI knows about
src/backend/sbx.ts         sbx via the CLI (execFile, --json, --no-input)
src/backend/mock.ts        demo backend with in-memory sample data
src/backend/stub.ts        placeholder for agentbox
src/backend/mcp-groups.ts  tool groups for the demo
src/repos.ts               repositories as a project source (gh/glab, git clone on the host)
src/kits.ts                kit references, kit settings, sbxenv.yaml
src/envstart.ts            what a sbxenv.yaml sets up, and how an existing sandbox differs
src/access.ts              "How to work with it": commands and opening in Terminal/IntelliJ
public/                    UI: HTML, CSS, one ES module, no build step
```

`npm test` runs the tests, `npm run typecheck` checks the types, `npm run build` builds into `dist/` (for a later `npx` start).

## Security

- Binds to `127.0.0.1` only and checks the Host header against DNS rebinding.
- The token arrives in the URL fragment (`#token=`), so it never ends up in server logs. After that it lives in `sessionStorage`.
- Content Security Policy without inline scripts or inline styles.
- Folder selection and clone targets only inside your home directory, no hidden folders as clone targets.
- Repository URLs only as `https://` or `git@…`, nothing like `file://` or `ext::`.
- Commands for the terminal and the IDE are built only from the name and path that sbx reports, never from browser input.
  The one exception is the project folder of an environment file: it must be an existing folder in your home directory and is shell-quoted.
- A sandbox is only connected to or recreated from a file if it belongs to that project folder.
- `sbxenv.yaml` is only read and written as a regular file, never through a link. Applying it always happens in the
  terminal, where sbx shows its plan and asks.
