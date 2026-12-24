# Kits

[Kits](https://docs.docker.com/ai/sandboxes/customize/use-kits/) add tools to an sbx sandbox. The agent images come
without Java, Node.js, Go or Rust, for example; with a kit, every new sandbox has them from the start.

| Kit | Adds |
| --- | --- |
| [`java/`](java/) | JDK 21 (or 17, 25), Maven and, if wanted, Gradle |
| [`node/`](node/) | Node.js 24 (or 22, 26) with npm, pnpm and Yarn |
| [`python/`](python/) | Python 3.14 (or 3.12, 3.13, 3.15) with pip and uv |
| [`go/`](go/) | The latest Go, or the version you choose |
| [`rust/`](rust/) | The latest stable Rust, or the version you choose, with Cargo, Clippy, rustfmt and a C compiler |
| [`honeytoken/`](honeytoken/) | Fake credentials that point to a blocked trap domain: a tripwire for data exfiltration |
| [`undo/`](undo/) | Automatic snapshots of the project in a hidden Git ref, and `undo restore` to roll back |
| [`quality-gate/`](quality-gate/) | gitleaks and your own checks as a pre-commit hook, mutation tests on demand |
| [`offline/`](offline/) | Downloads dependencies when the sandbox is created, then blocks package registries for the agent |
| [`house-rules/`](house-rules/) | Your working rules for Claude Code, Codex and OpenCode in one place |
| [`agent-look/`](agent-look/) | Your own look for Claude Code: start message with your agent's name, status line, colors and spinner texts |

You can combine them in one sandbox.

The [egress diary](../tools/egress-diary/) is not a kit: a kit cannot see sbx's proxy log from inside the sandbox.
It is a small script on your computer, and pairs well with the honeytoken kit.

Tested with sbx 0.57.0. Kits are still marked experimental in sbx.

## Quick start

Clone this repository, then create a sandbox for your project:

```bash
sbx run --kit ~/javamark-agent-sandbox/kits/java claude ~/projects/my-app
```

The first time, sbx builds the kit, which takes a minute or so. After that it comes from the cache. Building works with
and without Docker Desktop.

Check that Java is there:

```bash
sbx exec <sandbox> mvn -v
```

The other kits work the same way; only the folder and the [arguments](#the-java-kit) differ.

Kits are fixed once a sandbox exists. To add or change one, create a new sandbox.

## Ways to use a kit

**Command line.** Arguments follow as `--kit-arg <kit>.<name>=<value>`:

```bash
sbx run --kit ~/javamark-agent-sandbox/kits/java --kit-arg java.jdk=25 --kit-arg java.gradle=true claude .
```

**IntelliJ plugin and web UI** (versions with kit support). When you create a sandbox, open **Kits (optional)** and write
one kit per line with its arguments:

```
~/javamark-agent-sandbox/kits/java jdk=25 gradle=true
```

**Environment file.** A `sbxenv.yaml` in the project folder, see the next section. Best for projects with several people.

Instead of a local folder, you can use a kit straight from Git, without cloning it first. This needs one
[setting](#which-kits-sbx-accepts):

```
git+https://github.com/mgoericke/javamark-agent-sandbox.git#ref=main&dir=kits/java
```

Put quotes around it on the command line. `main` can change; use a commit hash for `ref` to always get the same kit.

## Examples for `sbxenv.yaml`

Copy one of these into your project folder as `sbxenv.yaml` and change the name:

| Example | Contents |
| --- | --- |
| [`examples/maven/`](examples/maven/sbxenv.yaml) | Claude Code, JDK 21, Maven |
| [`examples/gradle/`](examples/gradle/sbxenv.yaml) | Codex, JDK 25, Gradle, port 8080, 8 GB of memory |
| [`examples/node/`](examples/node/sbxenv.yaml) | Claude Code, Node.js 24, port 3000 |
| [`examples/python/`](examples/python/sbxenv.yaml) | Claude Code, Python 3.13, uv |
| [`examples/go/`](examples/go/sbxenv.yaml) | Claude Code, latest Go |
| [`examples/rust/`](examples/rust/sbxenv.yaml) | Claude Code, latest stable Rust, 8 GB of memory |
| [`examples/team/`](examples/team/sbxenv.yaml) | Kit from your own registry, Maven with your own repository |
| [`examples/guarded/`](examples/guarded/sbxenv.yaml) | Java plus honeytoken, undo, quality gate, house rules, and the egress diary when the sandbox is removed |
| [`examples/offline/`](examples/offline/sbxenv.yaml) | Java with dependencies downloaded up front and no package registries afterwards |

The smallest one:

```yaml
schemaVersion: "1"
name: my-maven-app
agent: claude
workspace: .
kits:
  - git+https://github.com/mgoericke/javamark-agent-sandbox.git#ref=main&dir=kits/java
```

With a local kit and arguments:

```yaml
kits:
  - source: ../javamark-agent-sandbox/kits/java
    args:
      jdk: "25"
      gradle: "true"
```

Then, in the project folder:

```bash
sbx env plan
```

```bash
sbx env run
```

`plan` only shows what would happen. `run` shows it again, asks, creates the sandbox and starts the agent. In the plugin and
the web UI, **New sandbox** finds the file by itself.

Most later changes to the file, such as another kit, only take effect when you create the sandbox again. See
[what happens when you change the file](../docs/kits.md#what-happens-when-you-change-the-file).

All fields are in the [sbx docs](https://docs.docker.com/ai/sandboxes/configuration/environment-files/).

## Which kits sbx accepts

sbx only uses kits from allowed sources. These settings apply to all your sandboxes. `set` replaces the whole list, so
include the entries you want to keep.

Show the current values:

```bash
sbx settings ls
```

Allow the kits in this repository through Git, in addition to the sbx defaults:

```bash
sbx settings set kit.allowedSources '["docker.io/","dhi.io/","github.com/mgoericke/"]'
```

Kits from local folders are allowed by default and need no setting. If they were turned off:

```bash
sbx settings set kit.allowLocalKits true
```

Back to the default:

```bash
sbx settings unset kit.allowedSources
```

### Example for teams and organizations

Only accept kits from your own registry, and no local ones:

```bash
sbx settings set kit.allowedSources '["docker.io/sbx/","ghcr.io/my-org/"]'
```

```bash
sbx settings set kit.allowLocalKits false
```

Keep `docker.io/sbx/`: the built-in agents are kits from there. Optionally, get images from Docker Hub through
your own mirror:

```bash
sbx settings set platform.images.registryMirror registry.example.com/docker-remote
```

These are settings of each user, who can also change them back.

To publish the Java kit in your registry, use Docker Buildx (`sbx kit push` is only for older kit formats):

```bash
docker buildx build kits/java -f kits/java/java.yaml --platform linux/amd64,linux/arm64 -t ghcr.io/my-org/java:1.0 --push
```

`jdk` and `gradle` are fixed when the kit is published; add for example `--build-arg jdk=25`. `mavenMirror` can still be
chosen for each sandbox. The other kits work the same way: `version` is fixed, the address of your own repository is not.

## The Java kit

| Argument | Values | Default |
| --- | --- | --- |
| `jdk` | `17`, `21`, `25` (Eclipse Temurin) | `21` |
| `gradle` | `true`, `false` | `false` |
| `mavenMirror` | URL of a Maven repository to use instead of all others | none |

- **Gradle:** projects with a wrapper (`./gradlew`) don't need `gradle=true`.
- **Network:** the kit allows Maven Central, the Gradle plugin portal and the Gradle downloads, which include `github.com`.
  Allow any other repository yourself:
  ```bash
  sbx policy allow network nexus.example.com
  ```
- **Your own Maven repository:** `mavenMirror=https://nexus.example.com/repository/maven-public/` writes a mirror for
  everything into Maven's global `settings.xml`. It does not set up a login and does not affect Gradle.
- **Certificates:** the kit adds the sbx proxy's certificate to the JDK. Without it, Java cannot connect to hosts that sbx
  inserts a secret for.
- **Versions:** the kit takes the latest patch versions of the JDK, Maven 3.9 and Gradle 9 at the time it is built.

## The Node.js kit

| Argument | Values | Default |
| --- | --- | --- |
| `version` | `22`, `24`, `26` | `24` |
| `registry` | URL of an npm registry to use instead of registry.npmjs.org | none |

- **pnpm and Yarn** come through [Corepack](https://github.com/nodejs/corepack). It downloads the version in the project's
  `packageManager` field on first use. Without that field you get the latest pnpm and Yarn 1.
- **Network:** the kit allows the npm and Yarn registries, the Yarn downloads and `nodejs.org`.
- **Your own registry:** `registry=https://nexus.example.com/repository/npm/` applies to npm and to Corepack's downloads. A
  project's `.npmrc` wins. It does not set up a login. For the packages that pnpm and Yarn install, set the registry in
  the project (`.npmrc` or `.yarnrc.yml`).
- **`node_modules`** made on macOS or Windows can contain programs that do not run in the sandbox, and the other way round.
  Run `npm ci` again when you switch.
- **Node.js 22** prints a warning about `EnvHttpProxyAgent`. It comes from the proxy setting of sbx and is harmless.

## The Python kit

| Argument | Values | Default |
| --- | --- | --- |
| `version` | `3.12`, `3.13`, `3.14`, `3.15` | `3.14` |
| `index` | URL of a package index to use instead of pypi.org, usually ending in `/simple` | none |

- **Do you need it?** The images for Claude Code and Codex already contain Python 3.14, pip and uv; the one for OpenCode does
  not. The kit gives every agent the same version, the one you choose.
- **Packages:** `pip install` without a virtual environment works and installs into the agent's home folder.
- **Network:** the kit allows `pypi.org` and `files.pythonhosted.org`.
- **Your own index:** `index=https://nexus.example.com/repository/pypi/simple` applies to pip and uv. It does not set up a login.
- **`.venv`** folders made on macOS or Windows do not work in the sandbox, and uv replaces them. The
  [example](examples/python/sbxenv.yaml) therefore keeps uv's environment outside the project folder.
- **Building the kit** downloads Python from GitHub, not from Docker Hub.

## The Go kit

| Argument | Values | Default |
| --- | --- | --- |
| `version` | a Go version such as `1.26` or `1.26.1`, or `1` for the latest | `1` |
| `proxy` | URL of a Go module proxy to use instead of proxy.golang.org | none |

- **Other versions:** if a project's `go.mod` asks for a newer Go, Go downloads it by itself.
- **Programs** from `go install` end up in `/go/bin`, which is in the `PATH`.
- **Network:** the kit allows `proxy.golang.org`, `sum.golang.org` and `storage.googleapis.com`.
- **Your own proxy:** Go still checks modules against `sum.golang.org`. For private modules, set `GOPRIVATE` or `GONOSUMDB`
  under `env` in the `sbxenv.yaml`.
- **cgo** and `go test -race` need a C compiler:
  ```bash
  sbx exec <sandbox> sudo apt-get install -y gcc libc6-dev
  ```

## The Rust kit

| Argument | Values | Default |
| --- | --- | --- |
| `version` | a Rust version such as `1.95`, or `1` for the latest stable | `1` |
| `registry` | URL of a sparse Cargo registry to use instead of crates.io | none |

- **Other toolchains:** `rustup` works, and a project's `rust-toolchain.toml` is respected.
- **Programs** from `cargo install` end up in `~/.local/bin`, which is in the `PATH`.
- **C compiler:** Rust needs one for linking. The kit installs `gcc` from the Debian packages when the sandbox is created.
  Crates that need more, such as OpenSSL, need their package too: `sudo apt-get install libssl-dev`.
- **Network:** the kit allows crates.io and `static.rust-lang.org`, and the Debian packages only while the sandbox is created.
- **Your own registry:** `registry=https://nexus.example.com/repository/cargo/` replaces crates.io for every project. It does
  not set up a login.

## The honeytoken kit

A tripwire. When the sandbox is created, the kit writes fake but real-looking credentials into the agent's home folder:

| File | Contents |
| --- | --- |
| `~/.aws/credentials`, `~/.aws/config` | Two AWS profiles; `endpoint_url` sends the AWS CLI and SDKs to the trap host |
| `~/.git-credentials` | A GitHub-style token for `git.<trap domain>` |
| `~/.netrc`, `~/.npmrc` | A login for `api.<trap domain>`, a token for `registry.<trap domain>` |
| `~/.config/billing-service/.env` | Database URL, API token and Vault token of a made-up production service |

Every value is new for each sandbox. Existing files are never overwritten, and nothing goes into your project folder.

| Argument | Values | Default |
| --- | --- | --- |
| `trapDomain` | Domain the fake credentials point to | `corp.internal` |

**How you notice.** sbx does not look inside outgoing requests, so the kit cannot match the fake values themselves.
Instead, every fake credential only works with a host under the trap domain, and the kit blocks that domain with a
deny rule. Deny wins over every allow rule, even `*`. Any attempt to use a honeytoken, by the agent or by a
prompt-injected script, shows up as a blocked request:

```bash
sbx policy log <sandbox>
```

The [egress diary](../tools/egress-diary/) checks this for you and reports an `ALARM`. A quick self-test:

```bash
sbx exec <sandbox> sh -c 'curl -s https://vault.corp.internal || true'
python3 tools/egress-diary/egress-diary.py <sandbox>
```

- **Only for testing?** No. It is great for demos and for testing an agent, but it can also stay on in daily use: the
  files sit unused in the home folder. Leave it out where the sandbox needs real AWS credentials in `~/.aws`.
- **Limits.** It catches careless or injected use of credentials, not an agent that looks for traps: the kit's
  descriptor is visible inside the sandbox under `/usr/share/sandbox/kit/`. `.internal` is reserved for private use,
  so the trap domain cannot belong to someone else on the internet. If you change it, pick one you control.

## The undo kit

Takes a snapshot of the project every 20 seconds, but only when something changed. The snapshots are Git commits in
the ref `refs/undo/snapshots`: they do not touch your branches, your staging area or `HEAD`, and `git log`,
`git branch` and a normal `git push` don't show or send them. `.gitignore` applies.

```bash
sbx exec <sandbox> undo list
sbx exec <sandbox> undo diff 3c197dc
sbx exec <sandbox> undo restore 3c197dc
```

`restore` puts every file back as it was, removes files that came later, and takes a snapshot first, so a restore can
be undone too. The agent learns about the commands from the kit and is asked to use them instead of
`git reset --hard`. Your commits and branches stay as they are.

| Argument | Values | Default |
| --- | --- | --- |
| `interval` | Seconds between two checks | `20` |

- The project folder is shared with your computer, so the snapshots are in your repository too. On your computer,
  without the kit: `git log refs/undo/snapshots` and `git restore --source=<snapshot> --worktree -- :/`.
- Delete all snapshots: `git update-ref -d refs/undo/snapshots`.
- Waits quietly until the project folder is a Git repository. Snapshots are not taken while the sandbox is stopped.

## The quality gate kit

Every `git commit` in the sandbox first runs [gitleaks](https://github.com/gitleaks/gitleaks) on the staged changes,
then your check command. If either fails, the commit is refused. The agent can run the same with `quality-gate`, and
mutation tests with `quality-gate --mutation`: surviving mutants show tests that run code without checking it.

| Argument | Values | Default |
| --- | --- | --- |
| `check` | Command for every commit, e.g. `mvn -q -B verify`, `npm test`, `npx eslint .` | none |
| `mutation` | Command for `quality-gate --mutation`, e.g. `mvn -q -B org.pitest:pitest-maven:mutationCoverage` or `npx stryker run` | none |
| `gitleaks` | gitleaks version, fixed when the kit is built | `8.30.1` |

What happens on `git commit`:

1. gitleaks scans the staged changes. Found a secret: the commit is refused.
2. Your `check` command runs in the repository root. It fails: the commit is refused.
3. The project's own `.git/hooks/pre-commit` runs, if there is one.

Values for `check` and `mutation` by language (the tools come from the matching toolchain kit or the project):

| Language | `check` | `mutation` |
| --- | --- | --- |
| Java (Maven) | `mvn -q -B verify` | `mvn -q -B org.pitest:pitest-maven:mutationCoverage` |
| Java (Gradle) | `./gradlew check` | `./gradlew pitest` (needs the PIT Gradle plugin in the project) |
| JavaScript/TypeScript | `npm test` or `npx eslint . && npm test` | `npx stryker run` (needs Stryker in the project) |
| Python | `ruff check . && pytest` | `mutmut run` |
| Go | `go vet ./... && go test ./...` | none built in |
| Rust | `cargo clippy -- -D warnings && cargo test` | `cargo mutants` |

Keep `check` fast: it runs on every commit. Mutation tests take minutes, so the agent runs them on demand before it calls
a change done.

- The hook is set system-wide in the sandbox (`core.hooksPath`), so your project's `.git` folder stays unchanged. The
  project's own `.git/hooks/pre-commit` still runs afterwards. Projects with their own `core.hooksPath` (husky,
  lefthook) keep theirs, and the gate does not run there.
- Mutation testing needs the tools in the sandbox: PIT comes through Maven or Gradle (Java kit), Stryker through npm.
- **Limits.** `git commit --no-verify` skips every hook. The agent is told not to do that, and the configuration
  belongs to root, but a hook is a guard rail, not a lock. CI remains the real gate.

## The offline kit

When the sandbox is created, the kit looks at the project folder and downloads what the build needs: `npm ci` (or
pnpm, Yarn), `pip download` for `requirements*.txt`, `uv sync`, Maven `dependency:go-offline`, Gradle
`assemble testClasses`, `go mod download`, `cargo fetch`. Only the tools that are in the sandbox are used, so combine
it with the matching toolchain kit and **list it after that kit**. Then it switches npm, pip, Maven, Gradle, Go and
Cargo to offline mode and blocks these hosts for the agent: the npm, PyPI, Maven, Gradle, Go and crates.io registries,
GitHub and GitLab.

| Argument | Values | Default |
| --- | --- | --- |
| `prefetch` | `auto`: download as above; `none`: only block | `auto` |

- **Your own mirrors** from the toolchain kits (`registry`, `index`, `proxy`, `mavenMirror`) are used for the downloads too.
  Their hosts are not blocked afterwards; add them yourself with `sbx policy deny network <host>` if needed.
- **Not fully offline.** The agent still needs its model API, and other domains your policy allows stay reachable.
  The kit closes the usual ways to fetch code. For less, start from a stricter global policy than `balanced`.
- Blocking GitHub also blocks `git push` from the sandbox. Push from your computer.
- A failed download is reported in the sandbox's creation output, but does not stop the sandbox.
- New dependencies need a new sandbox. That is the point.

## The house rules kit

Your working rules, written once, for every agent. The kit installs no programs; it only carries text. When the sandbox
is created, sbx puts that text where the agent looks for its instructions: the global `CLAUDE.md` for Claude Code,
`AGENTS.md` for Codex and OpenCode. Every agent in every sandbox then knows your rules, without copying them into each
project.

The kit ships sensible defaults (follow the code's style, small changes, tests, no secrets, Conventional Commits).
**Copy the folder and write your own rules** into `house-rules.yaml`, then use your copy as the kit:

```yaml
capabilities:
  - type: com.docker.sandbox/agent-context@2
    config:
      delivery: inline
      content: |
        # House rules
        - Add or update tests for every behavior change.
        - Commit messages follow Conventional Commits.
```

- **`agent-context@2`** is the [capability](#writing-your-own-kit) for "instruction text for the agent". The kit
  doesn't say which file the text goes into: sbx knows that from the agent (`claude`, `codex`, `opencode`).
- **`delivery`:** `inline` puts the text straight into the agent's instructions, so it always reads it. `progressive`
  only adds a pointer, and the agent reads the text when it needs it. For rules, `inline` is the better choice.
- **Projects:** project-specific rules stay in the project's own `CLAUDE.md` or `AGENTS.md`. Those apply on top and
  win where they differ.

| Argument | Values | Default |
| --- | --- | --- |
| `extra` | One more rule for this sandbox, without copying the kit, e.g. `Answer in German.` | none |
| `context_delivery` | `inline` or `progressive`, see above | `inline` |

## The agent look kit

Makes Claude Code in the sandbox yours, and shows at a glance that you are in a sandbox and not on your computer:

- **Start message:** the name of your agent or sandbox, below the Claude Code logo
- **Status line:** `⛱` and the name, model, folder (unless it has the same name), Git branch (`●` = uncommitted changes), context usage and cost
- **Colors:** a muted theme for dark and one for light terminals
- **Spinner texts:** "Building sandcastles…" instead of "Pondering…", or your own

```yaml
kits:
  - source: git+https://github.com/mgoericke/javamark-agent-sandbox.git#ref=main&dir=kits/agent-look
    args:
      name: Mark's Agent
      theme: dark
```

| Argument | Values | Default |
| --- | --- | --- |
| `name` | Name of your agent or sandbox | `Agent Sandbox` |
| `banner` | `text` (one line) or `small` (three lines of thin letters) | `text` |
| `theme` | `dark`, `light` (for a dark or light terminal), `none` (Claude Code's own colors) | `dark` |
| `verbs` | Your own spinner texts, separated by commas | sandbox-themed ones |

- **Claude Code only.** Codex and OpenCode ignore it. The logo and the name "Claude Code" stay.
- **Banner:** names with letters that the banner font doesn't have, such as umlauts, appear as plain text, and so do very long ones.
- **Changing it:** the settings are in `/etc/claude-code/managed-settings.d/50-agent-look.json`, because sbx writes
  `~/.claude/settings.json` itself. They win over your own, so `/theme` has no lasting effect. Choose another theme with a
  new sandbox, or use `none`. Settings that an organization manages on claude.ai take the place of this file.
- **Status line in Docker's desktop app:** sbx uses the same setting to show the session there. The kit passes the data on.
- **Your own theme:** copy the folder and change the colors in `themes/`.

## MCP servers

MCP servers can't come from a kit. Register them in `sbxenv.yaml` under `mcp`, or in the plugin or web UI.

## Versions and updates

Each kit takes the latest patch version at the time it is built. sbx then keeps the built kit, so a new sandbox does not
automatically get a newer one.

## Writing your own kit

A kit is a folder with a descriptor (`<name>.yaml`) and, if it adds files, a Dockerfile (`<name>.dockerfile`). Under
`capabilities`, the descriptor lists what the kit needs from sbx or brings into the sandbox. Each entry has a type from
Docker's [kit specification](https://github.com/docker/sandbox-kit-spec): `com.docker.sandbox/` is the namespace and
`@1` or `@2` the version of that entry's format. The ones used in this folder:

| Type | Means | Used by |
| --- | --- | --- |
| `network-policy@1` | Domains to allow or deny, separately while the sandbox is created (`install`) and for the agent (`runtime`). Deny wins. | Java, Node.js, Python, Go, Rust, honeytoken, offline |
| `lifecycle@1` | Commands to run once when the sandbox is created (`install`) or at every start (`startup`) | most kits |
| `agent-context@2` | Instruction text for the agent | undo, quality gate, house rules |

The specification has more, such as credentials, ports and volumes; see its
[capability reference](https://github.com/docker/sandbox-kit-spec/tree/main/docs/spec/capabilities/com.docker.sandbox).

Copy `java/` as a starting point. The descriptor and the Dockerfile share their name with the folder. Check it with:

```bash
sbx kit validate ./kits/my-kit
```

The format is described in the [sbx docs](https://docs.docker.com/sandboxes/kits/author/).
