import { randomUUID } from "node:crypto";
import { defaultMcpGroups } from "./mcp-groups.ts";
import { encodeSetting } from "../kits.ts";
import {
  UserError,
  type AllowedDomain,
  type BackendInfo,
  type CreateSandboxInput,
  type EnvFile,
  type EnvPlan,
  type EnvStart,
  type KitInfo,
  type KitRef,
  type KitSetting,
  type KitSettingKey,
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
  private envFiles = new Map<string, string>();
  private kitSettings: KitSetting[] = ([
    ["kit.allowedSources", ["docker.io/", "dhi.io/"], "Allowed kit source prefixes."],
    ["kit.allowLocalKits", true, "Allow kits from local directories or ZIP files."],
    ["kit.requireSignature", false, "Require a valid signature from a trusted signer."],
    ["kit.trustedSigners", [{ identityRegexp: "^.*@docker\\.com$", issuer: "https://accounts.google.com" }], "Trusted signer policies."],
    ["platform.images.registryMirror", "", "Registry mirror for images from Docker Hub."],
  ] as [KitSettingKey, unknown, string][]).map(([key, value, description]) => ({ key, value, default: value, source: "default", description }));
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
    this.domains.set("nexus.intern.example", { domain: "nexus.intern.example", note: "Company Nexus", builtin: false });

    const running = [...this.sandboxes.values()].find((s) => s.status === "running")!;
    const demo: [number, string, string, string, NetworkEvent["action"], string?][] = [
      [1, "POST", "api.anthropic.com", "/v1/messages", "allowed"],
      [2, "GET", "registry.npmjs.org", "/typescript", "allowed"],
      [3, "GET", "pastebin.com", "/raw/abc123", "blocked", "Domain not allowed"],
      [5, "POST", "telemetry.example-tool.io", "/v2/events", "blocked", "Domain not allowed"],
      [8, "GET", "repo.maven.apache.org", "/maven2/org/springframework/", "allowed"],
      [9, "CONNECT", "169.254.169.254", "/", "blocked", "Link-local / metadata address"],
      [14, "GET", "raw.githubusercontent.com", "/some/repo/main/install.sh", "blocked", "Domain not allowed"],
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
    if (!s) throw new UserError(`Sandbox ${id} not found`, 404);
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
    return { id: "mock", label: "Demo (Mock)", available: true, version: "0.1.0", note: "No real sandbox. All data is in-memory sample data." };
  }

  async listSandboxes() {
    return [...this.sandboxes.values()].sort((a, b) => a.name.localeCompare(b.name));
  }

  async createSandbox(input: CreateSandboxInput) {
    if (!/^[a-z0-9][a-z0-9-]{1,40}$/.test(input.name)) {
      throw new UserError("Name: lowercase letters, digits and hyphens only (2 to 41 characters)");
    }
    if ([...this.sandboxes.values()].some((s) => s.name === input.name)) {
      throw new UserError(`A sandbox named "${input.name}" already exists`, 409);
    }
    if (!input.projectPath) throw new UserError("Please choose a project folder");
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
    if (s.status !== "stopped" && s.status !== "error") throw new UserError("Please stop the sandbox first", 409);
    this.sandboxes.delete(id);
  }

  async listSecrets() {
    return [...this.secrets.values()].map((s) => s.info).sort((a, b) => Number(a.scope !== "global") - Number(b.scope !== "global") || a.name.localeCompare(b.name));
  }

  async setSecret(name: string, value: string, hosts: string[], scope = "global") {
    if (scope !== "global") this.get(scope);
    if (!/^[A-Z_][A-Z0-9_]{0,63}$/.test(name)) throw new UserError("Name: uppercase letters, digits and _ (like an environment variable)");
    if (!value) throw new UserError("Value must not be empty");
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
    if (!/^(\*\.)?([a-z0-9-]+\.)+[a-z]{2,}$/.test(d)) throw new UserError("Invalid domain (e.g. example.com or *.example.com)");
    const entry: AllowedDomain = { domain: d, note: note?.trim() || undefined, builtin: false };
    this.domains.set(d, entry);
    return entry;
  }

  async removeDomain(domain: string) {
    const d = this.domains.get(domain);
    if (d?.builtin) throw new UserError("The agents' default domains cannot be removed here", 409);
    this.domains.delete(domain);
  }

  async networkLog({ limit, onlyBlocked }: { limit: number; onlyBlocked: boolean }) {
    return this.events.filter((e) => !onlyBlocked || e.action === "blocked").slice(0, limit);
  }

  async inspectKit(kit: KitRef): Promise<KitInfo> {
    const mixin = !/\/(claude|codex|opencode)(:|$)/.test(kit.source);
    return {
      source: kit.source,
      name: kit.source.split("/").pop()!.replace(/[:@#].*$/, ""),
      kind: mixin ? "mixin" : "sandbox",
      description: "Sample kit of the demo backend",
      domains: mixin ? ["cdn.example.com"] : [],
      installs: mixin ? ["Install the sample tool"] : [],
      args: [{ name: "version", default: "latest", required: false }],
    };
  }

  async listKitSettings() {
    return this.kitSettings;
  }

  private changeKitSetting(key: KitSettingKey, change: (s: KitSetting) => void) {
    const s = this.kitSettings.find((x) => x.key === key);
    if (!s) throw new UserError(`Unknown kit setting "${key}"`, 404);
    change(s);
    return this.kitSettings;
  }

  async setKitSetting(key: KitSettingKey, value: unknown) {
    encodeSetting(key, value);
    return this.changeKitSetting(key, (s) => { s.value = value; s.source = "override"; });
  }

  async resetKitSetting(key: KitSettingKey) {
    return this.changeKitSetting(key, (s) => { s.value = s.default; s.source = "default"; });
  }

  async readEnvFile(dir: string): Promise<EnvFile> {
    if (!dir) throw new UserError("Please choose a project folder");
    const content = this.envFiles.get(dir);
    return { path: `${dir}/sbxenv.yaml`, exists: content !== undefined, content: content ?? "" };
  }

  async writeEnvFile(dir: string, content: string, previous: string | null) {
    const now = await this.readEnvFile(dir);
    if ((now.exists ? now.content : null) !== previous) throw new UserError(`${now.path} was changed in the meantime. Reload it first.`, 409);
    this.envFiles.set(dir, content);
    return this.readEnvFile(dir);
  }

  async planEnvFile(dir: string): Promise<EnvPlan> {
    const f = await this.readEnvFile(dir);
    return f.exists ? { ok: true, text: `ENVIRONMENT\n  File:  ${f.path}\n\n(demo: nothing is checked)` } : { ok: false, text: "No environment file" };
  }

  async checkEnvStart(dir: string): Promise<EnvStart> {
    const { path, exists, content } = await this.readEnvFile(dir);
    if (!exists) return { path, exists };
    const name = content.match(/^name: "?([\w-]+)/m)?.[1] ?? "demo";
    const sandbox = [...this.sandboxes.values()].find((s) => s.name === name);
    return {
      path, exists, ok: true, name, agent: content.match(/^agent: "?([^"\n]+)/m)?.[1] ?? "claude",
      kits: ["docker.io/sbx/playwright:1.61.1"], folders: [dir], ports: ["8080"], options: ["memory: 8g"],
      hostCommands: ["initialize: ./scripts/prepare.sh"], plan: "(demo: nothing is checked)",
      sandbox: sandbox && { running: sandbox.status === "running", differences: ["Kit docker.io/sbx/playwright:1.61.1", "Port 8080"], fileWritable: false },
    };
  }

  async loadIdeAccess() {}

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
