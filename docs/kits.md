# Kits

[Kits](https://docs.docker.com/ai/sandboxes/customize/use-kits/) are sbx's way to extend a sandbox. The plugin and the
web UI let you choose kits, limit where they may come from, and maintain a project's environment file.
Checked against sbx 0.57.0. Kits and environment files are still marked experimental in sbx.

There are two kinds:

- An **add-on kit** (mixin) adds tools, files, environment variables or network rules to the agent.
- An **agent kit** (workload) is the agent itself with its image. A sandbox has exactly one. `claude`, `codex` and
  `opencode` are the built-in ones.

## Choosing kits for a new sandbox

Open **Kits (optional)** in the new sandbox dialog. Write one add-on kit per line, followed by its arguments:

```
docker.io/sbx/playwright:1.61.1
git+https://github.com/my-org/kits.git#ref=v1.0&dir=java-tools version=21
~/kits/my-tool
```

- Sources: a registry reference, `git+https://`, `git+ssh://`, or a folder or ZIP file with an absolute path or `~/`.
- Arguments are `name=value` without spaces. They are plain text, so don't put secrets in them.
- The **agent kit** field replaces the agent chosen above it.
- **Check kits** asks sbx what each kit is, which domains it opens and what it runs. It also shows when the settings
  below do not allow a kit.

Kits are fixed once the sandbox exists. To change them, create a new sandbox.

## Limiting kit sources

Teams and organizations that only want kits from certain sources can set that in the **Kits** tab (plugin) or on the
**Kits** page (web UI). These are sbx's own settings, so they also apply on the command line.

| Setting | sbx key | Default |
| --- | --- | --- |
| Allowed sources: prefixes such as `ghcr.io/my-org/` or `github.com/my-org/`, `*` for every remote source | `kit.allowedSources` | `docker.io/`, `dhi.io/` |
| Allow local kits: folders and ZIP files | `kit.allowLocalKits` | yes |
| Require a signature from a trusted signer | `kit.requireSignature` | no |
| Trusted signers: a cosign key, or identity and issuer | `kit.trustedSigners` | Docker employees |
| Registry mirror, used instead of Docker Hub for images and kits | `platform.images.registryMirror` | none |

A setting here is a user setting: whoever can change it can also undo it. If an administrator policy manages sbx, sbx
refuses values that go against it, and the UI shows that message.

## Environment file

A `sbxenv.yaml` in the project folder describes the project's sandbox. Commit it, and everyone gets the same one:

```yaml
schemaVersion: "1"
name: web-app
agent: claude
workspace: .
kits:
  - docker.io/sbx/playwright:1.61.1
  - source: git+https://github.com/my-org/kits.git#ref=v1.0&dir=java-tools
    args:
      version: "21"
additionalWorkspaces:
  - path: ../shared-docs
    readOnly: true
```

All fields are in the [sbx docs](https://docs.docker.com/ai/sandboxes/configuration/environment-files/).

1. **Create or open** the file. The plugin opens it in the editor, the web UI has its own.
2. **Check** it. This runs `sbx env plan`, which changes nothing. It does not check whether the kit settings allow the kits.
3. **Create or start the sandbox.** This runs `sbx env run` in the terminal. sbx shows its plan there and asks.

> **The file can run commands on your computer**, outside the sandbox: its `lifecycle` section and some kinds of secrets.
> An agent that can write to the project folder may be able to change it. Read the plan before you confirm it.

A sandbox created this way does not get the filtered IDE access automatically. Load it once the sandbox runs:
`sbx mcp load idea-safe --sandbox <name>`.
