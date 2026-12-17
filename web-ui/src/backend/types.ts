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

  getMcpSettings(): Promise<McpSettings>;
  updateMcpSettings(patch: Partial<Pick<McpSettings, "enabled" | "ideEndpoint">> & {
    groups?: { id: string; allowed: boolean }[];
    /** Remove the unfiltered IDE MCP entry. */
    removeUnfiltered?: boolean;
  }): Promise<McpSettings>;
}

export class NotImplementedError extends Error {
  constructor(backend: string, op: string) {
    super(`${backend}: "${op}" ist noch nicht angebunden`);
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
