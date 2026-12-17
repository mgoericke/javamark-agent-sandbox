import { execFile } from "node:child_process";
import { stat } from "node:fs/promises";
import { homedir } from "node:os";
import { isAbsolute, resolve } from "node:path";
import { defaultMcpGroups } from "./mcp-groups.ts";
import {
  UserError,
  type AgentType,
  type AllowedDomain,
  type BackendInfo,
  type CreateSandboxInput,
  type McpSettings,
  type NetworkEvent,
  type Sandbox,
  type SandboxBackend,
  type SandboxStatus,
  type SecretInfo,
} from "./types.ts";

/**
 * Docker Sandboxes (sbx) behind the SandboxBackend interface.
 *
 * Talks to sbx only through its CLI (`--json`, `--no-input`) via execFile, never
 * through a shell and never through the undocumented daemon socket. Secret values
 * go in over stdin, so they never show up in the process list or in logs.
 * Sandboxes are addressed by name; the UI's `id` is the sbx sandbox name.
 */

const AGENTS: Record<AgentType, string> = { "claude-code": "claude", codex: "codex", opencode: "opencode" };
const AGENT_BY_SBX: Record<string, AgentType> = { claude: "claude-code", codex: "codex", opencode: "opencode" };

/** Services sbx knows natively (`sbx secret set <service>`); all others become custom secrets. */
const BUILTIN_SERVICES: Record<string, string[]> = {
  anthropic: ["api.anthropic.com", "console.anthropic.com", "claude.ai"],
  openai: ["api.openai.com", "chatgpt.com"],
  github: ["api.github.com", "github.com", "raw.githubusercontent.com"],
  google: ["generativelanguage.googleapis.com", "aiplatform.googleapis.com"],
  groq: ["api.groq.com"],
  mistral: ["api.mistral.ai"],
  xai: ["api.x.ai"],
  cursor: ["cursor.com"],
  droid: ["api.factory.ai"],
  nebius: ["api.studio.nebius.com"],
};

/** Name under which the IntelliJ MCP server is registered with sbx. */
const MCP_NAME = "idea";
const DEFAULT_IDE_ENDPOINT = "http://127.0.0.1:64342/stream";

/** Labels for the default rule sets sbx ships with its "balanced" preset. */
const RULE_LABELS: Record<string, string> = {
  "default-ai-services": "sbx-Standard: KI-Dienste",
  "default-package-managers": "sbx-Standard: Paketmanager",
  "default-code-and-containers": "sbx-Standard: Code & Container",
  "default-cloud-infrastructure": "sbx-Standard: Cloud",
  "default-os-packages": "sbx-Standard: OS-Pakete",
  "default-cert-validation": "sbx-Standard: Zertifikatsprüfung",
};

interface RunOptions {
  stdin?: string;
  timeoutMs?: number;
}

export class SbxBackend implements SandboxBackend {
  private readonly bin: string;
  /** Notes typed in the UI for domains; sbx itself has no field for them. Kept only for this run. */
  private readonly domainNotes = new Map<string, string>();

  constructor(bin = process.env.SBX_BIN || "sbx") {
    this.bin = bin;
  }

  // ---------------------------------------------------------------- CLI

  private run(args: string[], opts: RunOptions = {}): Promise<string> {
    return new Promise((resolvePromise, reject) => {
      const child = execFile(
        this.bin,
        [...args, "--no-input"],
        { timeout: opts.timeoutMs ?? 60_000, maxBuffer: 32 * 1024 * 1024, env: { ...process.env, NO_COLOR: "1" } },
        (err, stdout, stderr) => {
          if (!err) return resolvePromise(stdout);
          if ((err as NodeJS.ErrnoException).code === "ENOENT") {
            return reject(new UserError("sbx ist nicht installiert (brew install --cask docker/tap/sbx)", 503));
          }
          reject(new UserError(cliError(stderr || stdout || err.message), 502));
        },
      );
      if (opts.stdin !== undefined) child.stdin?.end(opts.stdin);
      else child.stdin?.end();
    });
  }

  private async json<T>(args: string[]): Promise<T> {
    const out = await this.run([...args, "--json"]);
    try {
      return JSON.parse(out) as T;
    } catch {
      throw new UserError(`sbx lieferte kein gültiges JSON für "${args.join(" ")}"`, 502);
    }
  }

  // ---------------------------------------------------------------- info

  async info(): Promise<BackendInfo> {
    const base = { id: "sbx", label: "Docker sbx" };
    let version: string | undefined;
    try {
      version = (await this.run(["version"])).match(/v\d+\.\d+\.\d+/)?.[0];
    } catch (err) {
      return { ...base, available: false, note: (err as Error).message };
    }
    try {
      await this.json(["ls"]);
      return { ...base, available: true, version };
    } catch (err) {
      return { ...base, available: false, version, note: (err as Error).message };
    }
  }

  // ---------------------------------------------------------------- sandboxes

  async listSandboxes(): Promise<Sandbox[]> {
    const rows = await this.json<SbxListRow[]>(["ls"]);
    return rows.map(toSandbox).sort((a, b) => a.name.localeCompare(b.name));
  }

  private async getSandbox(name: string): Promise<Sandbox> {
    const s = (await this.listSandboxes()).find((x) => x.id === name);
    if (!s) throw new UserError(`Sandbox ${name} nicht gefunden`, 404);
    return s;
  }

  async createSandbox(input: CreateSandboxInput): Promise<Sandbox> {
    const name = checkName(input.name);
    const agent = AGENTS[input.agent];
    if (!agent) throw new UserError(`Unbekannter Agent "${input.agent}"`);
    const projectPath = await checkProjectPath(input.projectPath);

    if ((await this.listSandboxes()).some((s) => s.id === name)) {
      throw new UserError(`Eine Sandbox namens "${name}" gibt es schon`, 409);
    }

    // The MCP set is fixed at creation: attach IntelliJ only if it is registered.
    const mcp = (await this.mcpRegistered()) ? MCP_NAME : "none";
    // Secrets need no per-sandbox wiring: sbx injects global secrets in its proxy.
    await this.run(["create", "--name", name, "--static-mcp", mcp, agent, projectPath], { timeoutMs: 10 * 60_000 });
    if (!input.startNow) await this.run(["stop", name]);
    return this.getSandbox(name);
  }

  async startSandbox(id: string): Promise<Sandbox> {
    await this.getSandbox(id);
    await this.run(["run", "--detach", "--name", id], { timeoutMs: 5 * 60_000 });
    return this.getSandbox(id);
  }

  async stopSandbox(id: string): Promise<Sandbox> {
    await this.getSandbox(id);
    await this.run(["stop", id], { timeoutMs: 2 * 60_000 });
    return this.getSandbox(id);
  }

  async removeSandbox(id: string): Promise<void> {
    await this.getSandbox(id);
    await this.run(["rm", "--force", id], { timeoutMs: 2 * 60_000 });
  }

  // ---------------------------------------------------------------- secrets

  async listSecrets(): Promise<SecretInfo[]> {
    const data = await this.json<SbxSecretList>(["secret", "ls"]);
    const services: SecretInfo[] = (data.secrets ?? [])
      .filter((s) => s.name)
      .map((s) => ({ name: s.name!, scope: s.scope, hint: s.secret ?? "gespeichert", hosts: BUILTIN_SERVICES[s.name!] ?? [], updatedAt: "" }));
    const custom: SecretInfo[] = (data.custom_secrets ?? []).map((s) => ({
      name: s.env || s.placeholder,
      scope: s.scope,
      hint: s.secret ?? "••••",
      hosts: s.targets ?? [],
      updatedAt: "",
    }));
    return [...services, ...custom].sort(
      (a, b) => Number(a.scope !== "global") - Number(b.scope !== "global") || a.scope.localeCompare(b.scope) || a.name.localeCompare(b.name),
    );
  }

  /** ["--sandbox", name] for a sandbox scope; the sandbox must exist. */
  private async scopeArgs(scope: string): Promise<string[]> {
    if (scope === "global") return [];
    await this.getSandbox(scope);
    return ["--sandbox", scope];
  }

  async setSecret(name: string, value: string, hosts: string[], scope = "global"): Promise<SecretInfo> {
    name = name.trim();
    if (value.length < 8) throw new UserError("Der Wert muss mindestens 8 Zeichen lang sein");
    const service = name.toLowerCase();
    const scopeArgs = await this.scopeArgs(scope);
    const isService = Boolean(BUILTIN_SERVICES[service]) && hosts.length === 0;

    if (isService) {
      await this.run(["secret", "set", service, ...scopeArgs, "--force"], { stdin: value });
    } else {
      if (!/^[A-Z_][A-Z0-9_]{0,63}$/.test(name)) {
        throw new UserError("Name: Umgebungsvariable in Großbuchstaben, z. B. NEXUS_TOKEN (oder ein sbx-Dienst wie github ohne Hosts)");
      }
      const cleanHosts = hosts.map((h) => h.trim()).filter(Boolean);
      if (cleanHosts.length === 0) throw new UserError("Bitte mindestens einen Host angeben, an den das Secret gehen darf");
      for (const h of cleanHosts) checkHostPattern(h);
      // set-custom has no update by name: drop an older secret with the same env in this scope first.
      const old = await this.findCustom(name, scope);
      if (old) await this.run(["secret", "rm", "--placeholder", old.placeholder, ...scopeArgs, "--force"]);
      await this.run(["secret", "set-custom", ...scopeArgs, ...cleanHosts.flatMap((h) => ["--host", h]), "--env", name, "--value-stdin"], {
        stdin: value,
      });
    }
    const wanted = isService ? service : name;
    const found = (await this.listSecrets()).find((s) => s.name === wanted && s.scope === scope);
    if (!found) throw new UserError("Secret wurde gespeichert, taucht aber nicht in sbx secret ls auf", 502);
    return found;
  }

  private async findCustom(name: string, scope: string) {
    const data = await this.json<SbxSecretList>(["secret", "ls"]);
    return (data.custom_secrets ?? []).find((s) => s.scope === scope && (s.env === name || s.placeholder === name));
  }

  async removeSecret(name: string, scope = "global"): Promise<void> {
    const data = await this.json<SbxSecretList>(["secret", "ls"]);
    const scopeArgs = scope === "global" ? [] : ["--sandbox", scope];
    if ((data.secrets ?? []).some((s) => s.scope === scope && s.name === name)) {
      await this.run(["secret", "rm", name, ...scopeArgs, "--force"]);
      return;
    }
    const custom = await this.findCustom(name, scope);
    if (!custom) throw new UserError(`Secret ${name} nicht gefunden`, 404);
    await this.run(["secret", "rm", "--placeholder", custom.placeholder, ...scopeArgs, "--force"]);
  }

  // ---------------------------------------------------------------- network

  async listDomains(): Promise<AllowedDomain[]> {
    const { rules } = await this.json<{ rules: SbxRule[] }>(["policy", "ls"]);
    const out = new Map<string, AllowedDomain>();
    for (const r of rules) {
      if (r.resource_type !== "network" || r.decision !== "allow" || r.scope !== "global") continue;
      const builtin = r.provenance?.created_via === "default" || !r.editable;
      for (const domain of r.resources ?? []) {
        if (domain === "**") continue;
        if (out.has(domain) && !builtin) continue;
        const note = builtin ? (RULE_LABELS[r.id] ?? r.name) : this.domainNotes.get(domain);
        out.set(domain, { domain, note, builtin });
      }
    }
    return [...out.values()].sort((a, b) => Number(a.builtin) - Number(b.builtin) || a.domain.localeCompare(b.domain));
  }

  async addDomain(domain: string, note?: string): Promise<AllowedDomain> {
    domain = domain.trim().toLowerCase();
    checkHostPattern(domain);
    if (domain === "**" || domain === "*") throw new UserError("Alles freigeben geht bewusst nicht über die Oberfläche");
    await this.run(["policy", "allow", "network", domain]);
    if (note) this.domainNotes.set(domain, note);
    return { domain, note, builtin: false };
  }

  async removeDomain(domain: string): Promise<void> {
    const { rules } = await this.json<{ rules: SbxRule[] }>(["policy", "ls"]);
    const own = rules.find(
      (r) => r.resource_type === "network" && r.decision === "allow" && r.scope === "global" && r.editable &&
        r.provenance?.created_via !== "default" && r.resources?.includes(domain),
    );
    if (!own) {
      const isDefault = rules.some((r) => r.resources?.includes(domain));
      throw new UserError(isDefault ? `${domain} gehört zu einer sbx-Standardregel und lässt sich hier nicht entfernen` : `${domain} ist nicht freigegeben`, isDefault ? 400 : 404);
    }
    await this.run(["policy", "rm", "network", "--id", own.id, "--force"]);
    this.domainNotes.delete(domain);
  }

  async networkLog(opts: { limit: number; onlyBlocked: boolean }): Promise<NetworkEvent[]> {
    const limit = Math.max(1, Math.min(opts.limit || 100, 1000));
    const data = await this.json<{ allowed?: SbxLogRow[]; blocked?: SbxLogRow[] }>(["policy", "log", "--type", "network", "--limit", String(limit)]);
    const map = (row: SbxLogRow, action: NetworkEvent["action"]): NetworkEvent => ({
      time: row.last_seen,
      sandboxId: row.sandbox_id,
      sandboxName: row.sandbox_id,
      method: row.proxy_type === "network" ? "DNS" : "CONNECT",
      host: row.host,
      path: row.count > 1 ? `${row.count}×` : "",
      action,
      reason: action === "blocked" ? row.reason || row.rule : undefined,
    });
    const events = [
      ...(data.blocked ?? []).map((r) => map(r, "blocked")),
      ...(opts.onlyBlocked ? [] : (data.allowed ?? []).map((r) => map(r, "allowed"))),
    ];
    return events.sort((a, b) => b.time.localeCompare(a.time)).slice(0, limit);
  }

  // ---------------------------------------------------------------- IntelliJ MCP

  private async mcpRegistered(): Promise<boolean> {
    const servers = await this.json<{ name: string }[]>(["mcp", "ls"]);
    return servers.some((s) => s.name === MCP_NAME);
  }

  async getMcpSettings(): Promise<McpSettings> {
    const enabled = await this.mcpRegistered();
    let ideEndpoint = DEFAULT_IDE_ENDPOINT;
    if (enabled) {
      const text = await this.run(["mcp", "inspect", MCP_NAME]);
      ideEndpoint = text.match(/URL:\s*(\S+)/)?.[1] ?? ideEndpoint;
    }
    // sbx forwards every tool of a registered server; per-tool filtering arrives with
    // the IntelliJ plugin. Report the truth: all groups are reachable when enabled.
    const groups = defaultMcpGroups().map((g) => ({ ...g, allowed: enabled }));
    return { enabled, ideEndpoint, groups };
  }

  async updateMcpSettings(
    patch: Partial<Pick<McpSettings, "enabled" | "ideEndpoint">> & { groups?: { id: string; allowed: boolean }[] },
  ): Promise<McpSettings> {
    if (patch.groups?.length) {
      throw new UserError(
        "sbx gibt alle IntelliJ-Tools ungefiltert weiter. Die Auswahl einzelner Tool-Gruppen kommt mit dem IntelliJ-Plugin.",
        501,
      );
    }
    const current = await this.getMcpSettings();
    const enabled = patch.enabled ?? current.enabled;
    const endpoint = patch.ideEndpoint ? toHostEndpoint(patch.ideEndpoint) : current.ideEndpoint;

    if (current.enabled && (!enabled || endpoint !== current.ideEndpoint)) {
      await this.run(["mcp", "rm", MCP_NAME, "--force"]);
    }
    if (enabled && (!current.enabled || endpoint !== current.ideEndpoint)) {
      // The gateway runs on the host, so a loopback URL is right; it needs the SSRF opt-out.
      await this.run(["mcp", "add", MCP_NAME, "--url", endpoint, "--skip-ssrf-check"]);
    }
    return this.getMcpSettings();
  }
}

export const createSbxBackend = (): SandboxBackend => new SbxBackend();

// ------------------------------------------------------------------ helpers

interface SbxListRow {
  name: string;
  id: string;
  agent: string;
  status: string;
  last_used_at?: string;
  created_at: string;
  workspaces?: string[];
  effective_working_dir?: string;
}

interface SbxSecretList {
  secrets?: { scope: string; type?: string; name?: string; secret?: string }[];
  custom_secrets?: { scope: string; targets?: string[]; env?: string; placeholder: string; secret?: string }[];
}

interface SbxRule {
  id: string;
  name: string;
  scope: string;
  resource_type: string;
  decision: "allow" | "deny";
  resources?: string[];
  editable?: boolean;
  provenance?: { created_via?: string };
}

interface SbxLogRow {
  sandbox_id: string;
  host: string;
  proxy_type: string;
  rule?: string;
  reason?: string;
  count: number;
  last_seen: string;
}

function toSandbox(row: SbxListRow): Sandbox {
  const status = (["running", "stopped", "starting", "stopping"] as const).includes(row.status as never)
    ? (row.status as SandboxStatus)
    : "error";
  return {
    id: row.name,
    name: row.name,
    agent: AGENT_BY_SBX[row.agent] ?? "claude-code",
    projectPath: row.workspaces?.[0] ?? row.effective_working_dir ?? "",
    status,
    createdAt: row.created_at,
    startedAt: status === "running" ? row.last_used_at : undefined,
    detail: AGENT_BY_SBX[row.agent] ? (status === "error" ? `sbx-Status: ${row.status}` : undefined) : `Agent in sbx: ${row.agent}`,
  };
}

function cliError(text: string): string {
  const lines = text.split("\n").map((l) => l.trim()).filter(Boolean);
  const err = lines.find((l) => l.startsWith("error:"))?.replace(/^error:\s*/, "");
  const hint = lines.find((l) => l.startsWith("try:"))?.replace(/^try:\s*/, "");
  const msg = err ?? lines.at(-1) ?? "sbx-Aufruf fehlgeschlagen";
  return hint ? `${msg} (Tipp: ${hint})` : msg;
}

function checkName(name: string): string {
  name = (name ?? "").trim();
  if (!/^[a-z0-9][a-z0-9-]{0,61}[a-z0-9]$/.test(name) || name === "default") {
    throw new UserError("Name: nur Kleinbuchstaben, Ziffern und Bindestriche (2 bis 63 Zeichen)");
  }
  return name;
}

function checkHostPattern(host: string) {
  if (!/^(\*\*?\.)?[a-z0-9-]+(\.[a-z0-9-]+)*(:\d{1,5})?$/i.test(host)) {
    throw new UserError(`Ungültiger Host "${host}" (erlaubt z. B. api.example.com, *.example.com, host:8443)`);
  }
}

/** Only real project folders: inside the home directory, never the home directory itself. */
async function checkProjectPath(input: string): Promise<string> {
  if (!input) throw new UserError("Bitte einen Projektordner wählen");
  const home = homedir();
  const expanded = input === "~" ? home : input.startsWith("~/") ? resolve(home, input.slice(2)) : input;
  if (!isAbsolute(expanded)) throw new UserError("Projektordner muss ein absoluter Pfad sein");
  const path = resolve(expanded);
  if (path === home || !path.startsWith(home + "/")) {
    throw new UserError("Nur Projektordner unterhalb des Home-Verzeichnisses, nicht das Home-Verzeichnis selbst");
  }
  const st = await stat(path).catch(() => null);
  if (!st?.isDirectory()) throw new UserError(`Ordner ${path} gibt es nicht`);
  return path;
}

/** The UI may still carry the in-container style URL; the sbx gateway runs on the host. */
function toHostEndpoint(url: string): string {
  let u: URL;
  try {
    u = new URL(url);
  } catch {
    throw new UserError(`Ungültige MCP-URL "${url}"`);
  }
  if (u.protocol !== "http:" && u.protocol !== "https:") throw new UserError("MCP-URL muss mit http:// oder https:// beginnen");
  if (u.hostname === "host.docker.internal") u.hostname = "127.0.0.1";
  if (u.pathname === "/sse") u.pathname = "/stream";
  return u.toString();
}
