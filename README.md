# javamark-agent-sandbox

[![CI](https://github.com/mgoericke/javamark-agent-sandbox/actions/workflows/ci.yml/badge.svg)](https://github.com/mgoericke/javamark-agent-sandbox/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/mgoericke/javamark-agent-sandbox?label=Plugin)](https://github.com/mgoericke/javamark-agent-sandbox/releases/latest)
![IntelliJ](https://img.shields.io/badge/IntelliJ-2025.3%E2%80%932026.3-000?logo=intellijidea)
![macOS](https://img.shields.io/badge/macOS-tested-blue?logo=apple)
![Windows](https://img.shields.io/badge/Windows-untested-lightgrey?logo=windows)

**Start AI coding agents in isolated microVMs, right from IntelliJ.**

Claude Code, Codex and OpenCode each run in their own microVM. They see only the project folder you share,
reach only the domains you allow, and never get to see your API keys. They still stay connected to your IDE:
through a filtered MCP endpoint they can search, read inspections and refactor in IntelliJ, but they cannot
open a terminal or start a run configuration on your host.

You drive it from an **IntelliJ plugin**. If you don't use IntelliJ, there is a **web UI**.

<p align="center">
  <img src="docs/images/plugin-sandboxen.png" alt="IntelliJ plugin: Agent Sandbox tool window with a running and a stopped sandbox" width="80%">
</p>

**In the IntelliJ plugin:**

- Create, start, stop and delete a sandbox for the open project
- Agent session and shell right in the IntelliJ terminal
- Secrets global or per sandbox, allowed domains, a block log with one-click allow
- Clone a repository from GitHub or GitLab and open it as a sandbox
- Filtered IDE access for agents (`idea-safe`), limited to the sandbox's project folder

<p>
  <img src="docs/images/plugin-neue-sandbox.png" alt="Plugin: create a sandbox for the open project" width="49%">
  <img src="docs/images/plugin-secret-hinzufuegen.png" alt="Plugin: add a secret for all sandboxes or for one" width="49%">
</p>
<p>
  <img src="docs/images/plugin-netzwerk.png" alt="Plugin: allowed domains" width="49%">
  <img src="docs/images/plugin-secrets.png" alt="Plugin: secrets overview" width="49%">
</p>

> The screenshots still show the German UI. They will be replaced with English ones.

## Why

| Approach | Problem |
| --- | --- |
| Dev containers | Share the Docker daemon, and usually credentials, with the host. Too porous for agents. |
| A custom tool with firewall rules | Needs admin rights you don't get on a managed work laptop |
| Plain sbx | Isolates well, but it is CLI-only, and its IDE integration passes all 90 IntelliJ tools through unfiltered |

This repository builds on **Docker Sandboxes (`sbx`)** because it is often already approved in companies and
runs without admin rights. On top of it come a UI that takes care of the configuration and an MCP filter
that makes the IDE integration safe.

## Architecture

```mermaid
flowchart LR
  subgraph Mac["Your Mac (regular user, no sudo)"]
    IJ["IntelliJ IDEA<br/>MCP server :64342<br/>(no auth, all tools)"]
    PL["Plugin “Agent Sandbox”<br/>tool window + MCP filter<br/>idea-safe :64480 (token)"]
    UI["Web UI (optional)<br/>127.0.0.1 + token"]
    SBX["sbx daemon<br/>proxy · secrets · policy · MCP gateway"]
    PL -- "allowlist" --> IJ
    PL -- "sbx CLI" --> SBX
    UI -- "sbx CLI" --> SBX
    SBX -- "idea-safe only" --> PL
  end
  subgraph VM["microVM per sandbox"]
    AG["Agent<br/>Claude Code / Codex / OpenCode"]
    WS["Project folder<br/>(mounted)"]
  end
  AG -- "HTTPS via proxy" --> SBX
  SBX -- "allowed domains,<br/>secret injected" --> NET(("Internet"))
```

- **sbx** starts one microVM per sandbox using the macOS Hypervisor framework. The daemon runs as a user
  process. There are no firewall rules and no system service.
- The **proxy in the sbx daemon** is the only way out. Everything is blocked by default except a base
  allowlist (`sbx policy init balanced`). The proxy also injects the secrets.
- The **IntelliJ plugin** is both the UI and the security filter. It registers with sbx as the MCP server
  `idea-safe` and forwards only an allowlist of tools to the IDE's built-in MCP server.
- The **web UI** talks to the same sbx CLI. It is meant for people who don't use IntelliJ.

## Security model

| What | How it is protected |
| --- | --- |
| Files | The agent sees only the mounted project folder, not the rest of your Mac. |
| Network | Default deny through the sbx proxy, allowed per domain. Blocked requests end up in the log. The host's loopback is blocked. |
| Secrets | Stored in the macOS keychain. The sandbox only sees a placeholder, which the proxy replaces when calling the configured hosts, and only over HTTPS. A secret applies globally or to a single sandbox. |
| Git access | Repositories are cloned on the host. SSH keys and Git tokens never enter the sandbox. |
| IDE (MCP) | Only through `idea-safe`: token, allowlist, and every call limited to the calling sandbox's project folder. Terminal, run configurations, debugger, build, database and `inspection.kts` are blocked, as is any tool a future IDE version adds. The unfiltered `idea` entry is never attached to a sandbox. |
| UIs | The web UI listens on `127.0.0.1` only, requires a fresh token per start and checks the Host header against DNS rebinding. Commands run via `execFile`, never through a shell. |

**Limits:** The IDE itself runs outside the sandbox with your permissions. Whatever you run in IntelliJ,
such as a Gradle build with scripts the agent changed, runs on your host. Review changes to build files
before you run them from the IDE.

## Quick start

Requirements: macOS, Homebrew installed under your user, IntelliJ IDEA 2025.3 or newer.
On Windows, install sbx with `winget install -h Docker.sbx` instead of step 1's Homebrew line (untested, see [Platforms](#platforms)).

```bash
# 1. Install and set up sbx (once, no sudo)
brew trust docker/tap && brew install --cask docker/tap/sbx
sbx login
sbx policy init balanced
sbx settings set telemetry.disabled true && sbx daemon restart   # optional

# 2. Store secrets, e.g. your Anthropic key
sbx secret set anthropic

# 3. Build the plugin (or download the ZIP from the releases)
cd intellij-plugin && ./gradlew buildPlugin
```

4. In IntelliJ, install the ZIP via *Settings › Plugins › ⚙ › Install Plugin from Disk…*: either the
   ready-made one from the [releases](https://github.com/mgoericke/javamark-agent-sandbox/releases/latest)
   or your own build from `intellij-plugin/build/distributions/`.
5. Turn on the IDE's MCP server under *Settings › Tools › MCP Server*.
6. In the **Agent Sandbox** tool window, register the filtered IDE access with sbx.
7. Create a sandbox for the open project and start the agent in the terminal.

Plugin details: [intellij-plugin/README.md](intellij-plugin/README.md).

### Without IntelliJ: web UI

```bash
cd web-ui && npm install && npm start -- --backend sbx
```

Without `--backend sbx` it starts in demo mode with sample data. Details: [web-ui/README.md](web-ui/README.md).

<p>
  <img src="docs/images/web-ui-sandboxen.jpg" alt="Web UI: sandbox overview" width="49%">
  <img src="docs/images/web-ui-so-arbeitest-du.jpg" alt="Web UI: how to work with a sandbox" width="49%">
</p>
<p>
  <img src="docs/images/web-ui-secrets.jpg" alt="Web UI: secrets global or per sandbox" width="49%">
  <img src="docs/images/web-ui-repo-auswahl.jpg" alt="Web UI: create a sandbox from a GitHub repository" width="49%">
</p>

## Platforms

| Platform | sbx | This plugin and web UI |
| --- | --- | --- |
| macOS 14+ on Apple silicon | supported, installs via Homebrew without admin rights | **tested** |
| Windows 11 (x64) | supported natively via `winget install Docker.sbx`; local sandboxes need the Windows Hypervisor Platform, which an admin has to turn on once | not tested yet |
| WSL 2 | sbx can be used from WSL; it asks for confirmation before mounting a folder across the Windows/WSL boundary | not tested yet |
| Linux | supported (needs KVM, so bare metal or nested virtualization) | not tested yet |

The plugin is plain Kotlin and talks to sbx through its CLI, so it should work wherever sbx runs. So far it has
only been used on macOS. The web UI's "Open in Terminal" button is macOS-only. Reports from Windows, WSL and Linux
are very welcome. See the [sbx install docs](https://docs.docker.com/ai/sandboxes/install/) for the current
requirements.

## Working with a sandbox

| Goal | Command |
| --- | --- |
| Open an agent session (starts the sandbox if needed) | `sbx run --name <name>` |
| Shell inside the sandbox | `sbx exec -it <name> bash` |
| Load the filtered IDE access into a running sandbox | `sbx mcp load idea-safe --sandbox <name>` |
| What was blocked? | `sbx policy log` |

The project folder is mounted at the same path inside the sandbox. You see the agent's changes in the IDE
right away, and the other way round.

## Repository layout

| Folder | Contents | Status |
| --- | --- | --- |
| [`intellij-plugin/`](intellij-plugin/) | Tool window, sandbox management, MCP filter `idea-safe` (Kotlin, Gradle) | active, main UI |
| [`web-ui/`](web-ui/) | Local web UI (Node/TypeScript, no runtime dependencies) | frozen, optional |
| [`docs/`](docs/) | Background and research, see [docs/README.md](docs/README.md) | |

## Roadmap

- **JetBrains Marketplace:** publish the plugin on the official [JetBrains Marketplace](https://plugins.jetbrains.com/),
  so you can install and update it from *Settings › Plugins*. Until then, use the ZIP from the releases.
- **Windows and WSL:** test the plugin with sbx on Windows 11 and from WSL 2, and fix what comes up.

## More

- [SECURITY.md](SECURITY.md): reporting vulnerabilities, security model, known limits
- [CONTRIBUTING.md](CONTRIBUTING.md): development setup, rules for changes
- [CHANGELOG.md](CHANGELOG.md): changes per version
- Plugin ZIPs: [GitHub releases](https://github.com/mgoericke/javamark-agent-sandbox/releases)
