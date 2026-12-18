/**
 * The UI talks only to this interface. Concrete runtimes (sbx, agentbox, mock)
 * live behind it, so swapping the sandbox technology never touches the UI.
 */

export type AgentType = "claude-code" | "codex" | "opencode";

export type SandboxStatus = "running" | "stopped" | "starting" | "stopping" | "error";

export interface Sandbox {
  id: string;
  name: string;
  agent: AgentType;
  projectPath: string;
  status: SandboxStatus;
  createdAt: string;
  startedAt?: string;
  /** Free text from the backend, e.g. the last error. */
  detail?: string;
}

export interface CreateSandboxInput {
  name: string;
  agent: AgentType;
  projectPath: string;
  /** Names of secrets to inject via the proxy. */
  secrets: string[];
  startNow: boolean;
  /** Mixins to add to the agent. */
  kits: KitRef[];
  /** A workload kit to use instead of the built-in agent. */
  agentKit?: KitRef;
}

export interface KitRef {
  /** Registry reference, git+https://, git+ssh:// or absolute local path. */
  source: string;
  args: Record<string, string>;
}

export interface KitInfo {
  source: string;
  name: string;
  /** "sandbox" is an agent (workload), "mixin" an add-on. */
  kind: string;
  description: string;
  /** Domains the kit opens for the sandbox. */
  domains: string[];
  /** Commands the kit runs inside the sandbox when it is created. */
  installs: string[];
  args: { name: string; default?: string; required: boolean; description?: string; options?: string[] }[];
}

export type KitSettingKey =
  | "kit.allowedSources"
  | "kit.allowLocalKits"
  | "kit.requireSignature"
  | "kit.trustedSigners"
  | "platform.images.registryMirror";

export interface KitSetting {
  key: KitSettingKey;
  value: unknown;
  default: unknown;
  /** Where the value comes from, as sbx reports it; "default" if nothing is set. */
  source: string;
  description: string;
}

/** sbxenv.yaml in a project folder. */
export interface EnvFile {
  path: string;
  exists: boolean;
  content: string;
}

export interface EnvPlan {
  ok: boolean;
  /** Output of `sbx env plan`, or its error. */
  text: string;
}

export interface SecretInfo {
  /** "global" or the sandbox id the secret is limited to. */
  scope: string;
  name: string;
  /** Only the backend ever sees the value; the UI gets a hint like "sk-…a1b2". */
  hint: string;
  /** Hosts the secret may be sent to (proxy injects it only there). */
  hosts: string[];
  updatedAt: string;
}

export interface AllowedDomain {
  domain: string;
  note?: string;
  builtin: boolean;
}

export interface NetworkEvent {
  time: string;
  sandboxId: string;
  sandboxName: string;
  method: string;
  host: string;
  path: string;
  action: "allowed" | "blocked";
  reason?: string;
}

export interface McpToolGroup {
  id: string;
  label: string;
  description: string;
  tools: string[];
  allowed: boolean;
  /** Groups that let the agent escape the sandbox (terminal, run configs, DB). */
  risky: boolean;
}

export interface McpSettings {
  enabled: boolean;
  /** URL of the IntelliJ MCP server on the host, reached through the proxy. */
  ideEndpoint: string;
  groups: McpToolGroup[];
  /** Set when the policy is not editable here, e.g. it comes from the IntelliJ plugin. */
  managedBy?: { name: string; note: string };
  /** An unfiltered IDE MCP entry is still registered and should be removed. */
  unfilteredRegistered?: boolean;
}

export interface BackendInfo {
  id: string;
  label: string;
  available: boolean;
  version?: string;
  note?: string;
}

export interface SandboxBackend {
  info(): Promise<BackendInfo>;

  listSandboxes(): Promise<Sandbox[]>;
  createSandbox(input: CreateSandboxInput): Promise<Sandbox>;
  startSandbox(id: string): Promise<Sandbox>;
  stopSandbox(id: string): Promise<Sandbox>;
  removeSandbox(id: string): Promise<void>;

  listSecrets(): Promise<SecretInfo[]>;
  /** scope: "global" (default) or a sandbox id. */
  setSecret(name: string, value: string, hosts: string[], scope?: string): Promise<SecretInfo>;
  removeSecret(name: string, scope?: string): Promise<void>;

  listDomains(): Promise<AllowedDomain[]>;
  addDomain(domain: string, note?: string): Promise<AllowedDomain>;
  removeDomain(domain: string): Promise<void>;

  networkLog(opts: { limit: number; onlyBlocked: boolean }): Promise<NetworkEvent[]>;

  /** Loads a kit without installing it; fails if the kit settings do not allow it. */
  inspectKit(kit: KitRef): Promise<KitInfo>;
  listKitSettings(): Promise<KitSetting[]>;
  setKitSetting(key: KitSettingKey, value: unknown): Promise<KitSetting[]>;
  resetKitSetting(key: KitSettingKey): Promise<KitSetting[]>;

  readEnvFile(dir: string): Promise<EnvFile>;
  /** previous: the content the edit started from, null if there was no file. */
  writeEnvFile(dir: string, content: string, previous: string | null): Promise<EnvFile>;
  /** Checks the saved file and shows what it would set up. Changes nothing. */
  planEnvFile(dir: string): Promise<EnvPlan>;

  getMcpSettings(): Promise<McpSettings>;
  updateMcpSettings(patch: Partial<Pick<McpSettings, "enabled" | "ideEndpoint">> & {
    groups?: { id: string; allowed: boolean }[];
    /** Remove the unfiltered IDE MCP entry. */
    removeUnfiltered?: boolean;
  }): Promise<McpSettings>;
}

export class NotImplementedError extends Error {
  constructor(backend: string, op: string) {
    super(`${backend}: "${op}" is not implemented yet`);
    this.name = "NotImplementedError";
  }
}

export class UserError extends Error {
  status: number;
  constructor(message: string, status = 400) {
    super(message);
    this.name = "UserError";
    this.status = status;
  }
}
