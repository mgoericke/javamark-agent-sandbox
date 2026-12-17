import { randomUUID } from "node:crypto";
import { defaultMcpGroups } from "./mcp-groups.ts";
import {
  UserError,
  type AllowedDomain,
  type BackendInfo,
  type CreateSandboxInput,
  type McpSettings,
  type NetworkEvent,
  type Sandbox,
  type SandboxBackend,
  type SecretInfo,
} from "./types.ts";

const now = () => new Date().toISOString();
const minutesAgo = (m: number) => new Date(Date.now() - m * 60_000).toISOString();

function hint(value: string): string {
  if (value.length <= 8) return "••••";
  return `${value.slice(0, 3)}…${value.slice(-4)}`;
}

/** In-memory backend with demo data, so the UI can be explored without any runtime. */
export class MockBackend implements SandboxBackend {
  private sandboxes = new Map<string, Sandbox>();
  private secrets = new Map<string, { value: string; info: SecretInfo }>();
  private domains = new Map<string, AllowedDomain>();
  private events: NetworkEvent[] = [];
  private mcp: McpSettings = {
    enabled: true,
    ideEndpoint: "http://host.docker.internal:64342/sse",
    groups: defaultMcpGroups(),
  };

  constructor() {
    const seed: Omit<Sandbox, "id">[] = [
      { name: "order-service", agent: "claude-code", projectPath: "~/projects/acme/order-service", status: "running", createdAt: minutesAgo(300), startedAt: minutesAgo(42) },
      { name: "billing-frontend", agent: "codex", projectPath: "~/projects/acme/billing-frontend", status: "stopped", createdAt: minutesAgo(2900) },
      { name: "playground", agent: "opencode", projectPath: "~/projects/ai/playground", status: "stopped", createdAt: minutesAgo(9000) },
    ];
    for (const s of seed) {
      const id = randomUUID().slice(0, 8);
      this.sandboxes.set(id, { id, ...s });
    }

    this.seedSecret("ANTHROPIC_API_KEY", "sk-ant-demo-0000000000a1b2", ["api.anthropic.com"]);
    this.seedSecret("GITHUB_TOKEN", "ghp_demo00000000000000c3d4", ["api.github.com", "github.com"]);

    for (const [domain, note] of [
      ["api.anthropic.com", "Claude Code"],
      ["api.openai.com", "Codex"],
      ["registry.npmjs.org", "npm"],
      ["repo.maven.apache.org", "Maven Central"],
      ["github.com", "Git"],
    ] as const) {
      this.domains.set(domain, { domain, note, builtin: true });
    }
    this.domains.set("nexus.intern.example", { domain: "nexus.intern.example", note: "Firmen-Nexus", builtin: false });

    const running = [...this.sandboxes.values()].find((s) => s.status === "running")!;
    const demo: [number, string, string, string, NetworkEvent["action"], string?][] = [
      [1, "POST", "api.anthropic.com", "/v1/messages", "allowed"],
      [2, "GET", "registry.npmjs.org", "/typescript", "allowed"],
      [3, "GET", "pastebin.com", "/raw/abc123", "blocked", "Domain nicht freigegeben"],
      [5, "POST", "telemetry.example-tool.io", "/v2/events", "blocked", "Domain nicht freigegeben"],
      [8, "GET", "repo.maven.apache.org", "/maven2/org/springframework/", "allowed"],
      [9, "CONNECT", "169.254.169.254", "/", "blocked", "Link-local / Metadaten-Adresse"],
      [14, "GET", "raw.githubusercontent.com", "/some/repo/main/install.sh", "blocked", "Domain nicht freigegeben"],
      [20, "POST", "api.github.com", "/repos/acme/order-service/pulls", "allowed"],
    ];
    this.events = demo.map(([m, method, host, path, action, reason]) => ({
      time: minutesAgo(m),
      sandboxId: running.id,
      sandboxName: running.name,
      method,
      host,
      path,
      action,
      reason,
    }));
  }

  private seedSecret(name: string, value: string, hosts: string[]) {
    this.secrets.set(`global/${name}`, { value, info: { name, scope: "global", hint: hint(value), hosts, updatedAt: minutesAgo(600) } });
  }

  private get(id: string): Sandbox {
    const s = this.sandboxes.get(id);
    if (!s) throw new UserError(`Sandbox ${id} nicht gefunden`, 404);
    return s;
  }

  /** Simulate an async state transition (starting → running) like a real VM boot. */
  private transition(s: Sandbox, via: Sandbox["status"], to: Sandbox["status"], ms: number) {
    s.status = via;
    setTimeout(() => {
      if (s.status !== via) return;
      s.status = to;
      if (to === "running") s.startedAt = now();
      else delete s.startedAt;
    }, ms);
  }

  async info(): Promise<BackendInfo> {
    return { id: "mock", label: "Demo (Mock)", available: true, version: "0.1.0", note: "Keine echte Sandbox. Alle Daten sind Beispieldaten im Speicher." };
  }

  async listSandboxes() {
    return [...this.sandboxes.values()].sort((a, b) => a.name.localeCompare(b.name));
  }

  async createSandbox(input: CreateSandboxInput) {
    if (!/^[a-z0-9][a-z0-9-]{1,40}$/.test(input.name)) {
      throw new UserError("Name: nur Kleinbuchstaben, Ziffern und Bindestriche (2 bis 41 Zeichen)");
    }
    if ([...this.sandboxes.values()].some((s) => s.name === input.name)) {
      throw new UserError(`Eine Sandbox namens "${input.name}" gibt es schon`, 409);
    }
    if (!input.projectPath) throw new UserError("Bitte einen Projektordner wählen");
    const id = randomUUID().slice(0, 8);
    const s: Sandbox = { id, name: input.name, agent: input.agent, projectPath: input.projectPath, status: "stopped", createdAt: now() };
    this.sandboxes.set(id, s);
    if (input.startNow) this.transition(s, "starting", "running", 2500);
    return s;
  }

  async startSandbox(id: string) {
    const s = this.get(id);
    if (s.status === "stopped" || s.status === "error") this.transition(s, "starting", "running", 2500);
    return s;
  }

  async stopSandbox(id: string) {
    const s = this.get(id);
    if (s.status === "running" || s.status === "starting") this.transition(s, "stopping", "stopped", 1200);
    return s;
  }

  async removeSandbox(id: string) {
    const s = this.get(id);
    if (s.status !== "stopped" && s.status !== "error") throw new UserError("Bitte die Sandbox zuerst stoppen", 409);
    this.sandboxes.delete(id);
  }

  async listSecrets() {
    return [...this.secrets.values()].map((s) => s.info).sort((a, b) => Number(a.scope !== "global") - Number(b.scope !== "global") || a.name.localeCompare(b.name));
  }

  async setSecret(name: string, value: string, hosts: string[], scope = "global") {
    if (scope !== "global") this.get(scope);
    if (!/^[A-Z_][A-Z0-9_]{0,63}$/.test(name)) throw new UserError("Name: Großbuchstaben, Ziffern und _ (wie eine Umgebungsvariable)");
    if (!value) throw new UserError("Wert darf nicht leer sein");
    const info: SecretInfo = { name, scope, hint: hint(value), hosts, updatedAt: now() };
    this.secrets.set(`${scope}/${name}`, { value, info });
    return info;
  }

  async removeSecret(name: string, scope = "global") {
    this.secrets.delete(`${scope}/${name}`);
  }

  async listDomains() {
    return [...this.domains.values()].sort((a, b) => Number(b.builtin) - Number(a.builtin) || a.domain.localeCompare(b.domain));
  }

  async addDomain(domain: string, note?: string) {
    const d = domain.trim().toLowerCase();
    if (!/^(\*\.)?([a-z0-9-]+\.)+[a-z]{2,}$/.test(d)) throw new UserError("Ungültige Domain (z. B. example.com oder *.example.com)");
    const entry: AllowedDomain = { domain: d, note: note?.trim() || undefined, builtin: false };
    this.domains.set(d, entry);
    return entry;
  }

  async removeDomain(domain: string) {
    const d = this.domains.get(domain);
    if (d?.builtin) throw new UserError("Standard-Domains der Agents lassen sich hier nicht entfernen", 409);
    this.domains.delete(domain);
  }

  async networkLog({ limit, onlyBlocked }: { limit: number; onlyBlocked: boolean }) {
    return this.events.filter((e) => !onlyBlocked || e.action === "blocked").slice(0, limit);
  }

  async getMcpSettings() {
    return this.mcp;
  }

  async updateMcpSettings(patch: Parameters<SandboxBackend["updateMcpSettings"]>[0]) {
    if (patch.enabled !== undefined) this.mcp.enabled = patch.enabled;
    if (patch.ideEndpoint !== undefined) this.mcp.ideEndpoint = patch.ideEndpoint;
    for (const g of patch.groups ?? []) {
      const target = this.mcp.groups.find((x) => x.id === g.id);
      if (target) target.allowed = g.allowed;
    }
    return this.mcp;
  }
}
