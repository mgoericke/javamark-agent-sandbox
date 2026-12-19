# Contributing

Thanks for your interest! Bug reports, ideas and pull requests are welcome.

## Before you start

- Please report **security vulnerabilities** as described in [SECURITY.md](SECURITY.md), not as an issue.
- Please discuss larger changes in an issue first, so nobody works in vain.
- The plugin and the web UI are two UIs for the same job. A new feature ideally lands in both.

## Development setup

Requirements: macOS, [sbx](https://docs.docker.com/ai/sandboxes/) (set up with `sbx login` and
`sbx policy init balanced`), JDK 21, IntelliJ IDEA 2025.3 or newer, Node.js 22.18 or newer for the web UI.

### IntelliJ plugin

```bash
cd intellij-plugin
./gradlew test          # filter logic: allowlist, paths, symlinks, sandbox identity
./gradlew runIde        # start a sandboxed IDE with the plugin
./gradlew buildPlugin   # ZIP in build/distributions/
```

More in [intellij-plugin/README.md](intellij-plugin/README.md).

### Web UI

```bash
cd web-ui
npm install
npm run typecheck
npm test
npm start               # demo mode with sample data; add -- --backend sbx to use real sbx
```

## Rules for changes

- **Security before convenience:** the MCP filter uses an **allowlist**. New IDE tools stay blocked until someone
  allows them on purpose. Every addition needs a reason in the PR explaining why the tool cannot run code on the
  host and cannot leave the project folder.
- **Never run commands through a shell:** sbx, git and other programs are called with argument lists
  (`execFile` or `GeneralCommandLine`), never as a concatenated shell string.
- **Never read or log secrets:** values go to sbx via stdin only and are never read back.
- **Tests:** changes to the filter need tests in `intellij-plugin/src/test`.
- **Language:** docs, UI texts, code and commit messages are in English. Translations of the UI are welcome.
- **Commits:** follow [Conventional Commits](#commit-messages). Releases and release notes are generated from them.

## Commit messages

Releases are made automatically from the commit messages on `main`
([Conventional Commits](https://www.conventionalcommits.org/)). PRs are squash-merged, so the **PR title** becomes the
commit on `main`; a check makes sure it fits the format:

```text
<type>(<optional scope>): <subject in lowercase, imperative>
```

| Type | Example | Release |
|---|---|---|
| `feat` | `feat(plugin): choose kits when creating a sandbox` | minor (0.7.1 → 0.8.0) |
| `fix` | `fix(web-ui): keep the token after a reload` | patch (0.8.0 → 0.8.1) |
| `perf` | `perf(plugin): list sandboxes without blocking the UI` | patch |
| `docs`, `refactor`, `test`, `build`, `ci`, `chore` | `docs: explain sbxenv.yaml` | none |
| `!` after the type, or a `BREAKING CHANGE:` footer | `feat(plugin)!: drop IntelliJ 2025.3` | major |

Scopes in use: `plugin`, `web-ui`, `kits`, `docs`. `feat` and `fix` show up in the release notes, so write the subject
for users.

## Pull requests

1. Fork or create a branch from `main`.
2. Run the tests and the type check.
3. Open a PR using the template and describe what changes and how you tested it.
