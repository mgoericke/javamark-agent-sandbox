# Agent Sandbox – IntelliJ plugin

Runs coding agents (Claude Code, Codex, OpenCode) in [Docker sbx](https://docs.docker.com/ai/sandboxes/) sandboxes,
straight from IntelliJ.

## Features

The **Agent Sandbox** tool window (right sidebar) does everything through the sbx command line. There is no second
program, token or browser.

| Tab | Content |
|---|---|
| **Sandboxes** | All sandboxes with agent icon and colored status; the ones for the open project come first. **+** creates a sandbox for this project, from its `sbxenv.yaml` if there is one or from your choices (name, agent, filtered IDE access), and starts the agent in the IntelliJ terminal. If that sandbox already exists, it shows which changes to the file are not active yet and offers to recreate it. Also: **Open agent** (starts the sandbox if needed and attaches to the agent in the IntelliJ terminal), **Start in background** (starts the sandbox without the agent or a terminal), shell in sandbox, stop, delete (the project folder stays). Below the list is the log of all IDE calls from sandboxes. |
| **Secrets** | Secrets, global or per sandbox. Either sbx services (`github`, `anthropic`, `openai`, …) or custom variables such as `NEXUS_TOKEN`, which the proxy sends only to the listed hosts. The sandbox only sees placeholders. |
| **Network** | Allowed domains and the log of requests. You can allow a blocked host with one click. Entries are checked: a host needs a dot or a port, and URLs and paths are rejected. |
| **Kits** | Which kits sbx accepts (allowed sources, local kits, signatures, registry mirror), checking a kit, and the project's `sbxenv.yaml`. Kits for a new sandbox are chosen in the **+** dialog. See [docs/kits.md](../docs/kits.md). |
| **Guide** | How to work with a sandbox, and what the agent may do. |

Also:
- **Completion and validation for `sbxenv.yaml`** and kit descriptors in the YAML editor (keys, values, hover docs,
  errors while you type), through bundled JSON schemas. See [schemas](src/main/resources/schemas/README.md).
- A **banner** when the open project has no sandbox yet, and a **status bar icon** with the state of the project's sandbox.
- **New repository?** Clone with IntelliJ (*File › New › Project from Version Control*), then open the folder and create a sandbox
  for it. Your Git credentials stay on your Mac.
- A **warning when creating a sandbox** if Codex or OpenCode lacks access (OpenAI key, ChatGPT login or Anthropic API key;
  in sbx, the Claude subscription reaches only the Claude Code agent; OpenCode's own Claude Agent provider would need
  Claude Code logged in inside the sandbox, see [docs/codex-opencode-in-sbx.md](../docs/codex-opencode-in-sbx.md)).

### Filtered IDE access for agents (MCP)

The plugin opens `http://127.0.0.1:64480/mcp` with a random token (stored in the IDE password safe) and forwards only an
allowlist to the IDE's built-in MCP server: search, symbol info, call analysis, problems/lint, rename, imports, reformat,
read files, modules, dependencies, Git status. Terminal, run configurations, debugger, coverage, build, database,
inspection.kts and anything future IDE versions add stay blocked.

Every call is confined to the project folder of the calling sandbox. sbx sends the sandbox name along
(`--sandbox-identity-headers`), and the plugin looks up its folder with `sbx ls`. Paths outside the folder, URLs, archive
entries and symlinks pointing outside are rejected; the plugin always sets `projectPath` itself. The folder must be open in
IntelliJ as a project, exactly.

## Setup

1. In IntelliJ, open *Settings › Plugins › Marketplace*, search for **Agent Sandbox** and install it
   ([Marketplace page](https://plugins.jetbrains.com/plugin/37593-agent-sandbox)).
2. Or install a ZIP with *Settings › Plugins › ⚙ › Install Plugin from Disk…*: from the
   [Releases](https://github.com/mgoericke/javamark-agent-sandbox/releases) page (`agent-sandbox-intellij-<version>.zip`),
   or built with `./gradlew buildPlugin` (in `build/distributions/`). This replaces an older version.
3. The IDE's built-in MCP server must be enabled under *Settings › Tools › MCP Server* (default port 64342).
4. In the tool window, click **Register IDE access in sbx**. This stores the token as the sbx secret
   `mcp:idea-safe:token`, registers `idea-safe` and offers to remove the unfiltered `idea` entry.
5. New sandboxes created in the plugin get the access automatically. By hand: `sbx run --static-mcp idea-safe …`,
   or for a running sandbox `sbx mcp load idea-safe --sandbox <name>`.

Settings: *Settings › Tools › Agent Sandbox* (port, name in sbx, address of the IDE MCP server, path to sbx).

## Development

- Builds against the locally installed IDE (`localIdePath` in `gradle.properties`), otherwise against 2025.3.
  Supported: IntelliJ 2025.3 to 2026.3 (builds 253–263).
- All user-facing text is in `src/main/resources/messages/AgentSandboxBundle.properties`; the Guide tab is
  `src/main/resources/guide/guide.html`. Messages returned to agents over MCP are English text in the code.
- `./gradlew test` checks the filter logic (allowlist, paths, symlinks, missing sandbox identity), repo addresses, target
  folders, host validation, kit references and settings, and the access warnings.
- `SBX_LIVE=1 ./gradlew test` also reads secrets, domains, the log and kits from the real sbx; `SBX_LIVE_WRITE=1` creates a test
  domain and a test secret and removes them again.
- `./gradlew runIde -PopenProject=/path` starts a test IDE with the plugin.
- `./gradlew buildPlugin -PlocalIdePath=` builds against IntelliJ 2025.3 like the CI does (downloaded once).
- `./gradlew devMcpServer -Ptoken=…` starts the filter without the IDE against a running IntelliJ, for end-to-end tests
  through the sbx gateway (it does not check whether the project is open).

## Release

Releases are automatic. After every merge to `main`, the *Release* workflow runs
[semantic-release](https://semantic-release.gitbook.io/): it reads the commit messages since the last `plugin-v*` tag
(see [Commit messages](../CONTRIBUTING.md#commit-messages)), works out the next version, builds and tests against
IntelliJ 2025.3, creates the tag and a GitHub release with the ZIP and generated release notes. No version to bump,
no tag to push.

The plugin version is not stored in `build.gradle.kts`. The release passes `-PpluginVersion=<version>`; local builds
take it from `git describe` (e.g. `0.8.0-3-gabc1234`). To see what would be released, run the *Release* workflow by
hand with "dry run". CI builds the plugin and the web UI only when something changed there.

`main` is protected by the ruleset in [`.github/rulesets/protect-main.json`](../.github/rulesets/protect-main.json)
(changes only via squash-merged PRs, the "CI result" check must pass, no force push or deletion). To set it up again:
*Settings › Rules › Rulesets › New ruleset › Import a ruleset*.

### JetBrains Marketplace

The plugin is listed as [Agent Sandbox](https://plugins.jetbrains.com/plugin/37593-agent-sandbox). The *Release* workflow uploads each new version there, once these are set under *Settings › Secrets and variables › Actions*:

| Name | Kind | Value |
|---|---|---|
| `JETBRAINS_MARKETPLACE_TOKEN` | secret | token from *My Tokens* in the Marketplace profile |
| `MARKETPLACE_CHANNEL` | variable | `default` for the public channel; without this variable nothing is uploaded |
| `PLUGIN_CERTIFICATE_CHAIN`, `PLUGIN_PRIVATE_KEY`, `PLUGIN_PRIVATE_KEY_PASSWORD` | secrets, optional | [plugin signing](https://plugins.jetbrains.com/docs/intellij/plugin-signing.html) |

JetBrains reviews every version before it goes public. CI runs the Plugin Verifier (`./gradlew verifyPlugin`),
which JetBrains also runs on each upload. If an upload fails, use *Re-run failed jobs* on the *Release* run.
