# Security

This project exists to keep AI agents away from your machine, so we take security issues especially seriously.

## Reporting a vulnerability

Please **do not open a public issue**. Report vulnerabilities privately through GitHub:
*Security › Report a vulnerability* in this repository.

Helpful details:

- the affected component (IntelliJ plugin, web UI, docs) and the version or commit
- what an agent inside the sandbox can achieve with it, such as running commands on the host, touching files outside the project, reading secrets, or reaching the network past the policy
- steps to reproduce

We acknowledge reports within 7 days and follow up with an assessment.
Please give us time to ship a fix before you publish details.

## In scope

- **The `idea-safe` MCP filter in the plugin:** any way to call a blocked IDE tool, bypass the allowlist, or read
  or change files outside the calling sandbox's project folder. This includes path tricks, symlinks, archive
  entries and a missing or forged sandbox identity.
- **Token protection** of the MCP endpoint (`127.0.0.1:64480`) and of the web UI.
- **Web UI:** DNS rebinding, CSRF, command execution through input (repository URLs, paths, sandbox names),
  access without a token.
- **Commands on the host:** anything that gets input from a sandbox or the browser into a command on the host
  (terminal, IntelliJ, `git clone`, `sbx`).

## Out of scope

- Vulnerabilities in **sbx** itself, that is the microVM, proxy, secret injection or network policy. Please report those to Docker.
- Vulnerabilities in **IntelliJ IDEA** or its built-in MCP server. Please report those to JetBrains.
- Attacks that already require access to your user account on the host.

## Security model at a glance

| Layer | Protection | Provided by |
| --- | --- | --- |
| Isolation | one microVM per sandbox, only the project folder is mounted | sbx |
| Network | default deny through the host proxy, allowed per domain | sbx |
| Secrets | a placeholder inside the sandbox; the real value is injected on the host, over HTTPS only | sbx |
| IDE access | token, allowlist, limited to the calling sandbox's project folder | plugin (`idea-safe`) |
| UIs | `127.0.0.1` only, token, `execFile` instead of a shell | plugin, web UI |

## Known limits

- **The IDE runs outside the sandbox** with your permissions. If you start a build, a test or a run configuration
  in IntelliJ, build scripts the agent changed (Gradle, Maven, npm) run on the host. Review such changes first.
- IntelliJ's built-in MCP server has **no authentication** of its own. The filter only protects the path from
  the sandbox. Other programs on your machine can still reach `127.0.0.1:64342` directly.
- The unfiltered sbx entry `idea` would bypass the filter. The plugin and the web UI never attach it to a sandbox,
  and both offer to remove it.
- **Kits** run code inside the sandbox and can open network access for it. Check a kit before you use it, and keep
  `kit.allowedSources` short.
- **`sbxenv.yaml` can run commands on the host** (lifecycle hooks, secret helpers). sbx mounts the file read-only only in
  sandboxes created from it. In any other sandbox on that folder, the agent can change it. The plugin and the web UI
  therefore never approve its plan themselves: sbx shows the plan in the terminal and asks.
- Allowed domains are channels to the outside. An agent can send data to any allowed domain.
  Keep the allowlist short.
- Placeholder secrets protect the value, not its use: an agent can put the placeholder into requests to the
  allowed hosts.
