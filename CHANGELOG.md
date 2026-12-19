# Changelog

Changes up to 0.7.x. From the next release on, release notes are generated from the commit messages and published on
[GitHub Releases](https://github.com/mgoericke/javamark-agent-sandbox/releases). The entries under
"Unreleased" are not released yet and will be part of the next release. The version number is the IntelliJ plugin's.

## [Unreleased]

### Added

- **Kits** in the plugin and the web UI: choose add-on kits, or an agent kit instead of the built-in agent, when you
  create a sandbox. "Check kits" shows what a kit is, which domains it opens and what it runs.
- View and change the sbx settings that decide which kits are allowed: allowed sources, local kits, signatures,
  trusted signers and the registry mirror.
- Create, edit and check a project's `sbxenv.yaml`, and create its sandbox in the terminal.
- **One way to start, with or without `sbxenv.yaml`:** "New sandbox" finds the file, shows what it sets up and which
  commands it runs on your computer. For an existing sandbox it shows which changes are not active yet, and offers to
  connect anyway or to recreate the sandbox. Without a file, your choices can be saved as one.
- The filtered IDE access `idea-safe` is now also loaded into sandboxes created from `sbxenv.yaml`.
- Docs: which changes to `sbxenv.yaml` take effect when, and what is lost when a sandbox is recreated.

### Changed

- Docs, issue and PR templates and the web UI are now in English.

### Removed

- IntelliJ plugin: "Clone repo". IntelliJ can do this itself: clone with *Get from VCS*, then create a sandbox for the
  project. The web UI can still clone repositories.

### Kits

- New folder `kits/` with a Java kit (JDK 17, 21 or 25, Maven, optional Gradle), usage guide and `sbxenv.yaml` examples.

### Fixed

- Windows: the plugin and the web UI now find `sbx.exe` from `winget install Docker.sbx`
  (`%LOCALAPPDATA%\DockerSandboxes\bin`) or the machine-wide install, even when the IDE was started before the
  install and still has the old PATH. Commands in the IntelliJ terminal use PowerShell syntax there.
- The sbx path in the plugin settings may be the executable or its folder; a wrong path now says so instead of
  falling back silently. `SBX_BIN` in the web UI works the same way.

## [0.6.0] – 2026-12-17

First public version.

### IntelliJ plugin

- "Agent Sandbox" tool window listing all sbx sandboxes, with the open project's sandboxes on top. Start, stop
  and delete; deleting keeps the project folder.
- Create a sandbox for the open project from a dialog (name, agent, filtered IDE access), started in the IntelliJ terminal.
- Agent session (`sbx run`) and shell (`sbx exec`) in the IntelliJ terminal.
- Filtered IDE access `idea-safe`: a token-protected MCP endpoint on `127.0.0.1:64480` with an allowlist.
  Every call is limited to the calling sandbox's project folder. One-click registration with sbx.
- Secrets global or per sandbox, allowed domains, and a block log with one-click allow.
- Clone a repository (GitHub via `gh`, GitLab via `glab`) with a visible target folder.
- Custom icons, status colors, agent icons, a notification banner and a status bar widget.
- Warning when no credentials are stored yet for Codex or OpenCode.

### Web UI

- Local UI on `127.0.0.1` with a token, backed by sbx or running in demo mode.
- Sandboxes from a folder or a repository, secrets global or per sandbox, domains, network log,
  and a "how to work with it" panel per sandbox.
- IntelliJ MCP only through `idea-safe`, with a warning about the unfiltered `idea` entry.

### Docs

- Research on sbx: installing without admin rights, secrets, network policy, IntelliJ MCP.
- Codex and OpenCode tested in sbx.

[Unreleased]: https://github.com/mgoericke/javamark-agent-sandbox/compare/plugin-v0.6.0...HEAD
[0.6.0]: https://github.com/mgoericke/javamark-agent-sandbox/releases/tag/plugin-v0.6.0
