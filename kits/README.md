# Kits

[Kits](https://docs.docker.com/ai/sandboxes/customize/use-kits/) add tools to an sbx sandbox. The agent images come
without Java, for example; with the Java kit, every new sandbox has it from the start.

| Kit | Adds |
| --- | --- |
| [`java/`](java/) | JDK 21 (or 17, 25), Maven and, if wanted, Gradle |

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
chosen for each sandbox.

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

## Writing your own kit

Copy `java/` as a starting point. The descriptor and the Dockerfile share their name with the folder. Check it with:

```bash
sbx kit validate ./kits/my-kit
```

The format is described in the [sbx docs](https://docs.docker.com/sandboxes/kits/author/).
