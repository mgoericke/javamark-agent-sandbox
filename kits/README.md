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

You can combine them in one sandbox.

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

## Versions and updates

Each kit takes the latest patch version at the time it is built. sbx then keeps the built kit, so a new sandbox does not
automatically get a newer one.

## Writing your own kit

Copy `java/` as a starting point. The descriptor and the Dockerfile share their name with the folder. Check it with:

```bash
sbx kit validate ./kits/my-kit
```

The format is described in the [sbx docs](https://docs.docker.com/sandboxes/kits/author/).
