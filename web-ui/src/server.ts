import { createServer, type IncomingMessage, type ServerResponse } from "node:http";
import { readFile, readdir } from "node:fs/promises";
import { timingSafeEqual } from "node:crypto";
import { homedir } from "node:os";
import { basename, dirname, extname, join, normalize, resolve, sep } from "node:path";
import { fileURLToPath } from "node:url";
import { accessGuide, envRunCommand, launch, launchEnv, type StepId } from "./access.ts";
import { SBX_AGENTS, checkName, checkSettingKey, envTemplate, parseKitLine, parseKitLines } from "./kits.ts";
import { WORKSPACE_DIR, displayPath, createGitRepoService, createMockRepoService, type RepoHost, type RepoService } from "./repos.ts";
import { NotImplementedError, UserError, type AgentType, type EnvFile, type SandboxBackend } from "./backend/types.ts";

const PUBLIC_DIR = fileURLToPath(new URL("../public/", import.meta.url));
const MIME: Record<string, string> = {
  ".html": "text/html; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".svg": "image/svg+xml",
};
const AGENTS: AgentType[] = ["claude-code", "codex", "opencode"];

export interface ServerOptions {
  backend: SandboxBackend;
  token: string;
  port: number;
}

function sameToken(a: string, b: string): boolean {
  const ab = Buffer.from(a);
  const bb = Buffer.from(b);
  return ab.length === bb.length && timingSafeEqual(ab, bb);
}

function send(res: ServerResponse, status: number, body: unknown) {
  const json = JSON.stringify(body);
  res.writeHead(status, { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" });
  res.end(json);
}

async function readJson(req: IncomingMessage): Promise<any> {
  let size = 0;
  const chunks: Buffer[] = [];
  for await (const chunk of req) {
    size += chunk.length;
    if (size > 64 * 1024) throw new UserError("Request too large", 413);
    chunks.push(chunk);
  }
  if (!chunks.length) return {};
  try {
    return JSON.parse(Buffer.concat(chunks).toString("utf8"));
  } catch {
    throw new UserError("Invalid JSON");
  }
}

/** Only list folders inside the home directory, for the project picker. */
async function listFolders(path: string | null) {
  const home = homedir();
  const target = resolve(path ? path.replace(/^~(?=$|\/)/, home) : home);
  if (target !== home && !target.startsWith(home + sep)) throw new UserError("Only folders inside your home directory", 403);
  const entries = await readdir(target, { withFileTypes: true }).catch(() => {
    throw new UserError("Folder not readable", 404);
  });
  const folders = entries
    .filter((e) => e.isDirectory() && !e.name.startsWith("."))
    .map((e) => e.name)
    .sort((a, b) => a.localeCompare(b));
  const display = (p: string) => (p === home ? "~" : "~" + p.slice(home.length));
  return { path: display(target), parent: target === home ? null : display(resolve(target, "..")), folders };
}

export function startServer({ backend, token, port }: ServerOptions) {
  // Demo repos with the mock backend; real gh/glab/git otherwise.
  let repoService: RepoService | undefined;
  const repos = async () => (repoService ??= (await backend.info()).id === "mock" ? createMockRepoService() : createGitRepoService());
  const allowedHosts = new Set([`127.0.0.1:${port}`, `localhost:${port}`]);

  const scopeOf = (v: unknown) => (typeof v === "string" && v && v !== "global" ? v : "global");

  async function findSandbox(id: string) {
    const s = (await backend.listSandboxes()).find((x) => x.id === id);
    if (!s) throw new UserError(`Sandbox ${id} not found`, 404);
    return s;
  }

  /** Adds a template while there is no file. */
  async function envFileView(file: EnvFile) {
    const dir = dirname(file.path);
    const name = basename(dir).toLowerCase().replace(/[^a-z0-9-]+/g, "-").replace(/^-+|-+$/g, "") || "sandbox";
    return { ...file, template: file.exists ? undefined : envTemplate(name, "claude") };
  }

  async function api(req: IncomingMessage, res: ServerResponse, url: URL) {
    const auth = req.headers.authorization ?? "";
    if (!auth.startsWith("Bearer ") || !sameToken(auth.slice(7), token)) return send(res, 401, { error: "Not signed in" });

    const method = req.method ?? "GET";
    const parts = url.pathname.split("/").filter(Boolean).slice(1).map(decodeURIComponent); // drop "api"
    const [resource, id, action] = parts;

    switch (`${method} ${resource}${id ? "/:id" : ""}${action ? "/" + action : ""}`) {
      case "GET info":
        return send(res, 200, await backend.info());

      case "GET sandboxes":
        return send(res, 200, await backend.listSandboxes());
      case "POST sandboxes": {
        const b = await readJson(req);
        if (!AGENTS.includes(b.agent)) throw new UserError("Unknown agent");
        return send(res, 201, await backend.createSandbox({
          name: String(b.name ?? "").trim(),
          agent: b.agent,
          projectPath: String(b.projectPath ?? "").trim(),
          secrets: Array.isArray(b.secrets) ? b.secrets.map(String) : [],
          startNow: Boolean(b.startNow),
          kits: parseKitLines(b.kits),
          agentKit: b.agentKit ? parseKitLine(String(b.agentKit)) : undefined,
        }));
      }
      case "POST sandboxes/:id/start":
        return send(res, 200, await backend.startSandbox(id!));
      case "POST sandboxes/:id/stop":
        return send(res, 200, await backend.stopSandbox(id!));
      case "GET sandboxes/:id/guide": {
        const sandbox = await findSandbox(id!);
        const secrets = (await backend.listSecrets().catch(() => [])).filter((x) => x.scope === "global" || x.scope === sandbox.id);
        return send(res, 200, { ...accessGuide((await backend.info()).id, sandbox), secrets });
      }
      case "POST sandboxes/:id/open": {
        const b = await readJson(req);
        const sandbox = await findSandbox(id!);
        const info = await backend.info();
        const step = accessGuide(info.id, sandbox).steps.find((x) => x.id === (b.step as StepId));
        if (!step) throw new UserError("Unknown step");
        if (info.id === "mock") return send(res, 200, { opened: false, demo: true, command: step.command });
        await launch(step, sandbox);
        return send(res, 200, { opened: true, command: step.command });
      }
      case "DELETE sandboxes/:id":
        await backend.removeSandbox(id!);
        return send(res, 200, { ok: true });

      case "GET secrets":
        return send(res, 200, await backend.listSecrets());
      case "PUT secrets/:id": {
        const b = await readJson(req);
        const hosts = String(b.hosts ?? "").split(/[\s,]+/).filter(Boolean);
        return send(res, 200, await backend.setSecret(id!, String(b.value ?? ""), hosts, scopeOf(b.scope)));
      }
      case "DELETE secrets/:id":
        await backend.removeSecret(id!, scopeOf(url.searchParams.get("scope")));
        return send(res, 200, { ok: true });

      case "GET domains":
        return send(res, 200, await backend.listDomains());
      case "POST domains": {
        const b = await readJson(req);
        return send(res, 201, await backend.addDomain(String(b.domain ?? ""), b.note));
      }
      case "DELETE domains/:id":
        await backend.removeDomain(id!);
        return send(res, 200, { ok: true });

      case "GET network-log": {
        const limit = Math.min(Number(url.searchParams.get("limit")) || 200, 1000);
        return send(res, 200, await backend.networkLog({ limit, onlyBlocked: url.searchParams.get("blocked") === "1" }));
      }

      case "POST kits/:id": {
        if (id !== "inspect") break;
        return send(res, 200, await backend.inspectKit(parseKitLine(String((await readJson(req)).kit ?? ""))));
      }
      case "GET kit-settings":
        return send(res, 200, await backend.listKitSettings());
      case "PUT kit-settings/:id":
        return send(res, 200, await backend.setKitSetting(checkSettingKey(id!), (await readJson(req)).value));
      case "DELETE kit-settings/:id":
        return send(res, 200, await backend.resetKitSetting(checkSettingKey(id!)));

      case "GET env-file":
        return send(res, 200, await envFileView(await backend.readEnvFile(url.searchParams.get("dir") ?? "")));
      case "PUT env-file": {
        const b = await readJson(req);
        const previous = typeof b.previous === "string" ? b.previous : null;
        return send(res, 200, await envFileView(await backend.writeEnvFile(String(b.dir ?? ""), String(b.content ?? ""), previous)));
      }
      case "POST env-file/:id": {
        const b = await readJson(req);
        const dir = String(b.dir ?? "");
        if (id === "plan") return send(res, 200, await backend.planEnvFile(dir));
        if (id === "check") return send(res, 200, await backend.checkEnvStart(dir));
        if (id === "create") {
          if (!AGENTS.includes(b.agent)) throw new UserError("Unknown agent");
          const name = checkName(String(b.name ?? ""));
          const agentKit = b.agentKit ? parseKitLine(String(b.agentKit)) : undefined;
          if (agentKit && Object.keys(agentKit.args).length) throw new UserError("sbxenv.yaml has no place for arguments of the agent kit");
          if ((await backend.listSandboxes()).some((s) => s.id === name)) throw new UserError(`A sandbox named "${name}" already exists`, 409);
          const content = envTemplate(name, agentKit?.source ?? SBX_AGENTS[b.agent as AgentType], parseKitLines(b.kits));
          return send(res, 201, await envFileView(await backend.writeEnvFile(dir, content, null)));
        }
        if (id !== "open") break;
        // Look again: the file or the sandbox may have changed since the page showed them.
        const start = await backend.checkEnvStart(dir);
        if (!start.exists) throw new UserError("This folder has no sbxenv.yaml");
        if (!start.ok) throw new UserError(start.error);
        if (start.conflict) throw new UserError(`The name "${start.name}" belongs to a sandbox of ${start.conflict}. Change the name in sbxenv.yaml.`, 409);
        const recreate = b.recreate === true;
        if (recreate && !start.sandbox) throw new UserError("There is no sandbox to recreate", 409);
        const command = envRunCommand(dirname(start.path), recreate ? start.name : undefined);
        if ((await backend.info()).id === "mock") return send(res, 200, { opened: false, demo: true, command });
        const opened = await launchEnv(command);
        // In the background: for a new sandbox this waits until the user has confirmed the plan.
        backend.loadIdeAccess(start.name, recreate || !start.sandbox)
          .catch((e) => console.error(`IDE access for ${start.name}: ${e.message}`));
        return send(res, 200, { opened, command });
      }

      case "GET mcp":
        return send(res, 200, await backend.getMcpSettings());
      case "PUT mcp":
        return send(res, 200, await backend.updateMcpSettings(await readJson(req)));

      case "GET repo-workspace":
        return send(res, 200, { dir: displayPath(WORKSPACE_DIR) });
      case "GET repo-providers":
        return send(res, 200, await (await repos()).providers());
      case "GET repos": {
        const host = url.searchParams.get("host") as RepoHost;
        if (host !== "github" && host !== "gitlab") throw new UserError("host must be github or gitlab");
        return send(res, 200, await (await repos()).list(host, url.searchParams.get("q") ?? ""));
      }
      case "POST repos/:id": {
        if (id !== "clone") break;
        const b = await readJson(req);
        return send(res, 200, await (await repos()).clone(String(b.url ?? ""), String(b.name ?? "").trim(), b.dir ? String(b.dir) : undefined));
      }

      case "GET folders":
        return send(res, 200, await listFolders(url.searchParams.get("path")));
    }
    send(res, 404, { error: "Unknown endpoint" });
  }

  async function serveStatic(res: ServerResponse, pathname: string) {
    const rel = normalize(pathname === "/" ? "index.html" : pathname.slice(1));
    const file = join(PUBLIC_DIR, rel);
    if (!file.startsWith(PUBLIC_DIR)) return send(res, 403, { error: "Verboten" });
    try {
      const body = await readFile(file);
      res.writeHead(200, {
        "content-type": MIME[extname(file)] ?? "application/octet-stream",
        "cache-control": "no-store",
        "content-security-policy": "default-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; frame-ancestors 'none'",
        "x-content-type-options": "nosniff",
        "referrer-policy": "no-referrer",
      });
      res.end(body);
    } catch {
      // SPA fallback: unknown paths get the app shell.
      if (!extname(rel)) return serveStatic(res, "/");
      send(res, 404, { error: "Not found" });
    }
  }

  const server = createServer(async (req, res) => {
    // Guard against DNS rebinding: the browser must address us as localhost.
    if (!allowedHosts.has(req.headers.host ?? "")) return send(res, 421, { error: "Wrong host" });
    const url = new URL(req.url ?? "/", `http://${req.headers.host}`);
    try {
      if (url.pathname.startsWith("/api/")) await api(req, res, url);
      else if (req.method === "GET") await serveStatic(res, url.pathname);
      else send(res, 405, { error: "Method not allowed" });
    } catch (err) {
      if (err instanceof UserError) send(res, err.status, { error: err.message });
      else if (err instanceof NotImplementedError) send(res, 501, { error: err.message });
      else {
        console.error(err);
        send(res, 500, { error: "Internal error" });
      }
    }
  });

  return new Promise<typeof server>((ok, fail) => {
    server.once("error", fail);
    server.listen(port, "127.0.0.1", () => ok(server));
  });
}
