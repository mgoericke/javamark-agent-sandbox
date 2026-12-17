import { execFile } from "node:child_process";
import { mkdir, stat } from "node:fs/promises";
import { homedir } from "node:os";
import { join, resolve, sep } from "node:path";
import { promisify } from "node:util";
import { UserError } from "./backend/types.ts";

/**
 * Repositories as a project source. Cloning happens on the host with the user's
 * own git setup (SSH keys, credential helper, gh/glab login), so no git
 * credentials ever enter a sandbox. The clone is then mounted like any folder.
 */

const run = promisify(execFile);

export type RepoHost = "github" | "gitlab";

export interface Repo {
  host: RepoHost;
  fullName: string;
  cloneUrl: string;
  description?: string;
  private: boolean;
  updatedAt?: string;
}

export interface RepoProviderStatus {
  host: RepoHost;
  label: string;
  /** CLI found and logged in, so repos can be listed. */
  connected: boolean;
  note: string;
}

export interface CloneResult {
  path: string;
  /** Already existed, so it was reused instead of cloned again. */
  reused: boolean;
}

export interface RepoService {
  providers(): Promise<RepoProviderStatus[]>;
  list(host: RepoHost, query: string): Promise<Repo[]>;
  /** parentDir: where to clone into (inside the home directory); default WORKSPACE_DIR. */
  clone(url: string, name: string, parentDir?: string): Promise<CloneResult>;
}

/** Fixed working folder for clones, outside the user's own project folders. */
export const WORKSPACE_DIR = process.env.AGENT_SANDBOX_WORKSPACE || join(homedir(), "agent-sandbox", "workspaces");
export const displayPath = (p: string) => (p.startsWith(homedir()) ? "~" + p.slice(homedir().length) : p);

/** https://host/owner/repo(.git) or git@host:owner/repo(.git) – nothing else (no file://, no ext::). */
const REPO_URL = /^(https:\/\/[\w.-]+(:\d+)?\/[\w./-]+?|git@[\w.-]+:[\w./-]+?)(\.git)?$/;

/** Clone target parent: must be inside the home directory (or the workspace dir). */
export function resolveParentDir(dir?: string): string {
  if (!dir?.trim()) return WORKSPACE_DIR;
  const home = homedir();
  const raw = dir.trim();
  const p = resolve(raw === "~" ? home : raw.startsWith("~/") ? join(home, raw.slice(2)) : raw);
  if (p !== WORKSPACE_DIR && !p.startsWith(home + sep)) throw new UserError("Zielordner muss in deinem Home-Verzeichnis liegen", 400);
  if (/(^|\/)\.[^/]/.test(p.slice(home.length))) throw new UserError("Versteckte Ordner sind als Ziel nicht erlaubt", 400);
  return p;
}

export function checkRepoUrl(url: string): string {
  const u = url.trim();
  if (!REPO_URL.test(u) || u.includes("..")) throw new UserError("Bitte eine https- oder SSH-Adresse eines Repos angeben (z. B. https://github.com/org/repo)");
  return u;
}

export function checkCloneName(name: string): string {
  if (!/^[a-z0-9][a-z0-9-]{1,40}$/.test(name)) throw new UserError("Name: nur Kleinbuchstaben, Ziffern und Bindestriche (2 bis 41 Zeichen)");
  return name;
}

const matches = (r: Repo, q: string) => !q || `${r.fullName} ${r.description ?? ""}`.toLowerCase().includes(q.toLowerCase());

// ---------------------------------------------------------------------------
// Real service: lists via gh / glab (their own login), clones via git.
// ---------------------------------------------------------------------------

async function cli(cmd: string, args: string[]): Promise<string> {
  const { stdout } = await run(cmd, args, { timeout: 20_000, maxBuffer: 8 * 1024 * 1024, env: { ...process.env, GIT_TERMINAL_PROMPT: "0" } });
  return stdout;
}

async function status(host: RepoHost): Promise<RepoProviderStatus> {
  const [cmd, label] = host === "github" ? ["gh", "GitHub"] : ["glab", "GitLab"];
  try {
    await cli(cmd, ["auth", "status"]);
    return { host, label, connected: true, note: `Angemeldet über die ${cmd}-CLI` };
  } catch (e: any) {
    const missing = e?.code === "ENOENT";
    return { host, label, connected: false, note: missing ? `${cmd}-CLI nicht installiert. Adresse manuell eingeben geht trotzdem.` : `Nicht angemeldet. Im Terminal: ${cmd} auth login` };
  }
}

export function createGitRepoService(): RepoService {
  return {
    providers: () => Promise.all([status("github"), status("gitlab")]),

    async list(host, query) {
      if (host === "github") {
        const out = await cli("gh", ["repo", "list", "--limit", "200", "--json", "nameWithOwner,url,description,isPrivate,updatedAt"]);
        return (JSON.parse(out) as any[])
          .map((r): Repo => ({ host, fullName: r.nameWithOwner, cloneUrl: `${r.url}.git`, description: r.description || undefined, private: r.isPrivate, updatedAt: r.updatedAt }))
          .filter((r) => matches(r, query));
      }
      const out = await cli("glab", ["api", "projects?membership=true&simple=true&per_page=100&order_by=last_activity_at"]);
      return (JSON.parse(out) as any[])
        .map((r): Repo => ({ host, fullName: r.path_with_namespace, cloneUrl: r.http_url_to_repo, description: r.description || undefined, private: r.visibility !== "public", updatedAt: r.last_activity_at }))
        .filter((r) => matches(r, query));
    },

    async clone(url, name, parentDir) {
      const src = checkRepoUrl(url);
      const parent = resolveParentDir(parentDir);
      const dest = join(parent, checkCloneName(name));
      if (await stat(dest).catch(() => null)) return { path: displayPath(dest), reused: true };
      await mkdir(parent, { recursive: true });
      try {
        await run("git", ["clone", "--", src, dest], { timeout: 10 * 60_000, env: { ...process.env, GIT_TERMINAL_PROMPT: "0" } });
      } catch (e: any) {
        const msg = String(e?.stderr ?? e?.message ?? "").trim().split("\n").pop();
        throw new UserError(`Klonen fehlgeschlagen: ${msg || "unbekannter Fehler"}`, 502);
      }
      return { path: displayPath(dest), reused: false };
    },
  };
}

// ---------------------------------------------------------------------------
// Mock service: demo repos, clone is simulated (nothing is written to disk).
// ---------------------------------------------------------------------------

export function createMockRepoService(): RepoService {
  const days = (d: number) => new Date(Date.now() - d * 86_400_000).toISOString();
  const repos: Repo[] = [
    { host: "github", fullName: "acme/order-service", cloneUrl: "https://github.com/acme/order-service.git", description: "Bestellabwicklung, Spring Boot", private: true, updatedAt: days(1) },
    { host: "github", fullName: "acme/billing-frontend", cloneUrl: "https://github.com/acme/billing-frontend.git", description: "Rechnungs-UI, Angular", private: true, updatedAt: days(3) },
    { host: "github", fullName: "mgoericke/dotfiles", cloneUrl: "https://github.com/mgoericke/dotfiles.git", private: false, updatedAt: days(20) },
    { host: "gitlab", fullName: "plattform/gateway", cloneUrl: "https://gitlab.example.com/plattform/gateway.git", description: "API-Gateway", private: true, updatedAt: days(2) },
    { host: "gitlab", fullName: "plattform/shared-libs", cloneUrl: "https://gitlab.example.com/plattform/shared-libs.git", description: "Gemeinsame Java-Bibliotheken", private: true, updatedAt: days(9) },
  ];
  return {
    async providers() {
      return [
        { host: "github", label: "GitHub", connected: true, note: "Demo-Daten" },
        { host: "gitlab", label: "GitLab", connected: true, note: "Demo-Daten" },
      ];
    },
    async list(host, query) {
      return repos.filter((r) => r.host === host && matches(r, query));
    },
    async clone(url, name, parentDir) {
      checkRepoUrl(url);
      const parent = resolveParentDir(parentDir);
      await new Promise((r) => setTimeout(r, 900));
      return { path: displayPath(join(parent, checkCloneName(name))), reused: false };
    },
  };
}
