# javamark-agent-sandbox

### IntelliJ plugin & web UI for [Docker Sandboxes (`sbx`)](https://docs.docker.com/ai/sandboxes/)

[![CI](https://github.com/mgoericke/javamark-agent-sandbox/actions/workflows/ci.yml/badge.svg)](https://github.com/mgoericke/javamark-agent-sandbox/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/mgoericke/javamark-agent-sandbox?label=Plugin)](https://github.com/mgoericke/javamark-agent-sandbox/releases/latest)
![IntelliJ](https://img.shields.io/badge/IntelliJ-2025.3%E2%80%932026.3-000?logo=intellijidea)
![macOS](https://img.shields.io/badge/macOS-tested-blue?logo=apple)
![Windows](https://img.shields.io/badge/Windows-untested-lightgrey?logo=windows)
[![License](https://img.shields.io/badge/License-Apache_2.0-blue)](LICENSE)

**javamark-agent-sandbox makes it easy to configure and start Docker Sandboxes (sbx) for Claude Code, Codex and OpenCode, from IntelliJ or a local web UI. It is not a sandbox itself.**

> **What this is:** a UI for Docker's `sbx`. An IntelliJ plugin and a local web UI that create, configure and start
> sbx sandboxes for you, plus a filter that gives agents safe access to your IDE.
>
> **What this isn't:** a new sandbox. The isolation (microVMs, network proxy, secret injection) comes entirely from
> sbx. Without sbx installed, this project does nothing. It is an independent project, not affiliated with Docker.

Claude Code, Codex and OpenCode each run in their own microVM. They see only the project folder you share,
reach only the domains you allow, and never get to see your API keys. They still stay connected to your IDE:
through a filtered MCP endpoint they can search, read inspections and refactor in IntelliJ, but they cannot
open a terminal or start a run configuration on your host.

sbx does the isolation. This project makes it comfortable: instead of a dozen CLI commands for sandboxes,
secrets, domains and MCP, you get an **IntelliJ plugin**
that sets everything up with a few clicks. Not using IntelliJ? The **web UI** does the same job from your browser.

## Quick start

Takes about five minutes. You need [Docker Sandboxes (sbx)](https://docs.docker.com/ai/sandboxes/) and either
IntelliJ IDEA 2025.3+ or Node.js 22.18+.

**1. Install sbx** (once, no admin rights)

macOS 14+ (Homebrew installed under your user):

```bash
brew trust docker/tap && brew install --cask docker/tap/sbx
```

Windows 11 (not tested by me yet):

```powershell
winget install -h Docker.sbx
```

On Windows, open a new, normal PowerShell window afterwards, otherwise `sbx` is not found
([details](docs/sbx-findings.md#windows-sbx-not-found-right-after-installing)).

**2. Log in and pick a network policy**

```bash
sbx login
sbx policy init balanced
sbx secret set anthropic                                          # optional: your Anthropic key
sbx settings set telemetry.disabled true && sbx daemon restart   # optional: no telemetry to Docker
```

**3a. In IntelliJ:** download the plugin ZIP from the [latest release](https://github.com/mgoericke/javamark-agent-sandbox/releases/latest)
and install it via *Settings › Plugins › ⚙ › Install Plugin from Disk…*. Open the **Agent Sandbox** tool window and
click **New sandbox for this project**. For filtered IDE access, turn on *Settings › Tools › MCP Server* and click
**Register IDE access in sbx** once. Details: [intellij-plugin/README.md](intellij-plugin/README.md).

**3b. Or in the browser:**

```bash
git clone https://github.com/mgoericke/javamark-agent-sandbox.git
cd javamark-agent-sandbox/web-ui && npm install && npm start -- --backend sbx
```

Want to look around first? Leave out `--backend sbx` and the web UI starts in demo mode with sample data, no sbx
needed. Details: [web-ui/README.md](web-ui/README.md).

<p align="center">
  <img src="docs/images/plugin-sandboxen.png" alt="IntelliJ plugin: Agent Sandbox tool window with a running sandbox for the open project" width="80%">
</p>

**In the IntelliJ plugin:**

- Create, start, stop and delete a sandbox for the open project
- Agent session and shell right in the IntelliJ terminal
- Secrets global or per sandbox, allowed domains, a block log with one-click allow
- Filtered IDE access for agents (`idea-safe`), limited to the sandbox's project folder
- [Kits](docs/kits.md): add tools to a sandbox, control which sources are allowed, maintain the project's `sbxenv.yaml`

<p>
  <img src="docs/images/plugin-neue-sandbox.png" alt="Plugin: create a sandbox for the open project" width="49%">
  <img src="docs/images/plugin-secret-hinzufuegen.png" alt="Plugin: add a secret for all sandboxes or for one" width="49%">
</p>
<p>
  <img src="docs/images/plugin-netzwerk.png" alt="Plugin: allowed domains" width="49%">
  <img src="docs/images/plugin-secrets.png" alt="Plugin: secrets overview" width="49%">
</p>

**In the web UI:**

- Create sandboxes from a local folder or a GitHub/GitLab repository, with a visible clone target
- Start, stop and remove sandboxes, with ready-to-copy commands or one-click open in Terminal and IntelliJ
- Secrets global or per sandbox, allowed domains, and a network log with one-click allow
- Shows whether the filtered IDE access is registered, and warns about the unfiltered one
- [Kits](docs/kits.md), the same as in the plugin

<p>
  <img src="docs/images/web-ui-sandboxen.jpg" alt="Web UI: sandbox overview" width="49%">
  <img src="docs/images/web-ui-so-arbeitest-du.jpg" alt="Web UI: how to work with a sandbox" width="49%">
</p>

<p>
  <img src="docs/images/web-ui-secrets.jpg" alt="Web UI: secrets global or per sandbox" width="49%">
  <img src="docs/images/web-ui-repo-auswahl.jpg" alt="Web UI: create a sandbox from a GitHub repository" width="49%">
</p>


> Some web UI screenshots still show the German UI. They will be replaced with English ones.

## Why

| Approach | Problem |
| --- | --- |
| Dev containers | Share the Docker daemon, and usually credentials, with the host. Too porous for agents. |
| Plain sbx | Isolates well, but everything is a CLI command, and its IDE integration passes all 90 IntelliJ tools through unfiltered |

This repository builds on **Docker Sandboxes (`sbx`)**: real microVMs, a proxy that keeps secrets out of the
sandbox, and on macOS no admin rights needed. On top of it come two UIs that take care of the configuration and
an MCP filter that makes the IDE integration safe.

## Architecture

```mermaid
flowchart LR
  subgraph Mac["Your Mac (regular user, no sudo)"]
    IJ["IntelliJ IDEA<br/>MCP server :64342<br/>(no auth, all tools)"]
    PL["Plugin “Agent Sandbox”<br/>tool window + MCP filter<br/>idea-safe :64480 (token)"]
    UI["Web UI<br/>127.0.0.1 + token"]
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

| Folder | Contents |
| --- | --- |
| [`intellij-plugin/`](intellij-plugin/) | Tool window, sandbox management, MCP filter `idea-safe` (Kotlin, Gradle) |
| [`web-ui/`](web-ui/) | Local web UI for any editor (Node/TypeScript, no runtime dependencies) |
| [`kits/`](kits/) | sbx kits to use in your sandboxes, with examples: Java, Node.js, Python, Go and Rust, plus honeytoken, undo, quality gate, offline and house rules |
| [`tools/`](tools/) | Host-side helpers, such as the [egress diary](tools/egress-diary/) |
| [`docs/`](docs/) | Background and research, see [docs/README.md](docs/README.md) |

This repository is developed in an sbx sandbox itself. [`sbxenv.yaml`](sbxenv.yaml) sets it up with the Java, Node.js
and Python kits plus undo, quality gate and house rules, all straight from the checkout. Run `sbx env run` in the
repository root, or use **New sandbox** in the plugin.

## Roadmap

- **JetBrains Marketplace:** publish the plugin on the official [JetBrains Marketplace](https://plugins.jetbrains.com/),
  so you can install and update it from *Settings › Plugins*. Until then, use the ZIP from the releases.
- **Windows and WSL:** test the plugin with sbx on Windows 11 and from WSL 2, and fix what comes up.

## More

- [SECURITY.md](SECURITY.md): reporting vulnerabilities, security model, known limits
- [CONTRIBUTING.md](CONTRIBUTING.md): development setup, rules for changes
- [CHANGELOG.md](CHANGELOG.md): changes per version
- Plugin ZIPs: [GitHub releases](https://github.com/mgoericke/javamark-agent-sandbox/releases)

## License

[Apache License 2.0](LICENSE). Copyright 2026 Mark Göricke.
