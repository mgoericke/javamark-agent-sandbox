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

Kits are fixed once the sandbox exists. To change them, [recreate the sandbox](#what-happens-when-you-change-the-file).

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

**Editing in IntelliJ:** the plugin registers a JSON schema for `sbxenv.yaml`, `~/.sbxenv.yaml` and `*.sbxenv.yaml`, and
Docker's kit schema for kit descriptors (YAML files starting with `# syntax=docker/sandbox-kit`). The YAML editor then
completes keys and values, shows each field's documentation on hover, and marks unknown keys and wrong values while you
type. sbx itself stays the judge: `sbx env plan` shows what it accepts. Other editors can use the same files from
[`intellij-plugin/src/main/resources/schemas/`](../intellij-plugin/src/main/resources/schemas/), for example with a
`# yaml-language-server: $schema=…` line.

### Starting a project with or without the file

There is one way to start: **New sandbox** (the **+** button in the plugin, **New sandbox** in the web UI). It looks for a
`sbxenv.yaml` in the project folder.

- **The project has the file.** You see what it sets up: agent, kits, folders, ports, resources, and the commands it runs
  on your computer. **Create sandbox** runs `sbx env run` in the terminal, where sbx shows its own plan and asks. You can
  also start **without the file**.
- **The project has no file.** Choose the agent and kits as usual. With **Save as sbxenv.yaml**, your choices are written to
  the project first and the sandbox is created from the file.
- **The sandbox already exists.** You see what is in the file but not active in the sandbox, and choose: **Connect** and
  keep working without these changes, or **Recreate sandbox**.

If the IDE access `idea-safe` is set up, it is loaded into these sandboxes too. In the plugin you can leave it out when you
create the sandbox. The plugin or the web UI must keep running until the new sandbox is there; otherwise load it yourself:
`sbx mcp load idea-safe --sandbox <name>`.

To edit the file, use **Create or open** in the plugin's **Kits** tab, or **Environment file** in the web UI. **Check** runs
`sbx env plan`, which changes nothing. It does not check whether the kit settings allow the kits.

> **The file can run commands on your computer**, outside the sandbox: its `lifecycle` section and some kinds of secrets.
> An agent that can write to the project folder may be able to change it. Read the plan before you confirm it.
> sbx mounts the file read-only, but only in sandboxes that were created with it.

### What happens when you change the file

sbx applies most of the file only when it creates the sandbox. `sbx env run` does not fail if the file has changed since: it
starts the old sandbox, even if the file now names another agent.

| Change in `sbxenv.yaml` | Takes effect |
| --- | --- |
| `env` | at the next start, in new agent sessions |
| `lifecycle.initialize` (commands on your computer) | at every start, and sbx asks every time |
| `entrypoint`, `cmd`, `mcp` | at the next start ¹ |
| `agent`, `kits` | when the sandbox is created again |
| `ports`, `additionalWorkspaces` | when the sandbox is created again ² |
| `sandboxOptions` (CPU, memory, …), `secrets` | when the sandbox is created again |
| `mounts`, `bindings` | when the sandbox is created again ¹ |
| `lifecycle.postCreate` | when the sandbox is created again |

¹ According to the sbx docs; the other rows were tested with sbx 0.57.0.
² Without recreating, you can add them to an existing sandbox with `sbx port publish <name> 8080` and
`sbx mount <name> <folder>`.

Network rules are not part of the file. Set them in the UI or with `sbx policy allow network`; they apply immediately.

After you have confirmed a plan once, `sbx env plan` no longer mentions an added folder that is still missing or a removed
kit that is still there. **New sandbox** therefore also compares the file with the sandbox itself. It does not notice a
changed kit or image behind the same version tag.

### What you lose when you recreate a sandbox

Recreating runs `sbx stop`, `sbx env rm` and `sbx env run` in the terminal. sbx asks before it deletes the old sandbox. If you
decline, it stays.

| Kept | Lost |
| --- | --- |
| The project folder and other folders from your computer | Programs and files that exist only in the sandbox |
| Global secrets and network rules | Secrets and network rules for only this sandbox |
| Claude's session history, if the sandbox uses the kit `docker.io/sbx/claude-sessions` | Agent session history otherwise |

`claude-sessions` finds the history by the sandbox name, so keep the name. The history is stored on your computer, and all
sandboxes with this kit can read and change each other's.

With `workspace.clone`, the agent works on a copy inside the sandbox: push or copy that work first.
