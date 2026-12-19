## What changes?

<!-- Briefly, from the user's point of view. -->

## Why?

<!-- Link the issue if there is one: Closes #… -->

## Security

- [ ] Agents get **no** additional access through this (IDE tools, files, network, secrets)
- [ ] or: additional access, justified below

<!-- For new IDE tools on the allowlist: why can the tool not run code on the host or leave the project folder? -->

## Tested

- [ ] `./gradlew test` (plugin)
- [ ] `npm run typecheck` (web UI)
- [ ] by hand with a real sbx sandbox, like this: …
- [ ] PR title follows [Conventional Commits](../CONTRIBUTING.md#commit-messages), e.g. `feat(plugin): …` (it decides the release)
