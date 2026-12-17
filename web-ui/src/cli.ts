#!/usr/bin/env node
import { randomBytes } from "node:crypto";
import { spawn } from "node:child_process";
import { mkdirSync, rmSync, writeFileSync } from "node:fs";
import { homedir } from "node:os";
import { join } from "node:path";
import { parseArgs } from "node:util";
import { MockBackend } from "./backend/mock.ts";
import { createAgentboxBackend, createSbxBackend } from "./backend/stub.ts";
import type { SandboxBackend } from "./backend/types.ts";
import { startServer } from "./server.ts";

const { values } = parseArgs({
  options: {
    port: { type: "string", short: "p", default: "7420" },
    backend: { type: "string", short: "b", default: "mock" },
    "no-open": { type: "boolean", default: false },
    help: { type: "boolean", short: "h", default: false },
  },
});

if (values.help) {
  console.log(`agent-sandbox-ui – local web UI for agent sandboxes

  --port, -p     port on 127.0.0.1 (default 7420)
  --backend, -b  mock | sbx | agentbox (default mock)
  --no-open      don't open the browser automatically
`);
  process.exit(0);
}

const backends: Record<string, () => SandboxBackend> = {
  mock: () => new MockBackend(),
  sbx: createSbxBackend,
  agentbox: createAgentboxBackend,
};
const make = backends[values.backend!];
if (!make) {
  console.error(`Unknown backend "${values.backend}". Allowed: ${Object.keys(backends).join(", ")}`);
  process.exit(1);
}

const port = Number(values.port);
// A fresh token per start: only whoever sees this terminal can open the UI.
const token = process.env.AGENT_SANDBOX_UI_TOKEN || randomBytes(24).toString("base64url");
const backend = make();

try {
  await startServer({ backend, token, port });
} catch (err: any) {
  console.error(err?.code === "EADDRINUSE" ? `Port ${port} is in use. Choose another port with --port.` : err);
  process.exit(1);
}

const url = `http://127.0.0.1:${port}/#token=${token}`;

// Tell local tools (the IntelliJ plugin) where the running UI is. The file is
// readable only by this user, like the token shown in this terminal.
const stateDir = join(homedir(), ".config", "agent-sandbox");
const stateFile = join(stateDir, "ui.json");
try {
  mkdirSync(stateDir, { recursive: true, mode: 0o700 });
  writeFileSync(stateFile, JSON.stringify({ port, token, pid: process.pid, backend: values.backend }), { mode: 0o600 });
  const cleanup = () => { try { rmSync(stateFile, { force: true }); } catch {} };
  process.on("exit", cleanup);
  for (const sig of ["SIGINT", "SIGTERM", "SIGHUP"] as const) process.on(sig, () => process.exit(0));
} catch (err) {
  console.error(`Note: could not write ${stateFile}`, err);
}

const info = await backend.info();
console.log(`\n  Agent Sandbox UI is running (backend: ${info.label})\n\n  ${url}\n\n  Reachable from this machine only. Press Ctrl+C to quit.\n`);

if (!values["no-open"]) {
  const opener = process.platform === "darwin" ? "open" : process.platform === "win32" ? "explorer" : "xdg-open";
  spawn(opener, [url], { stdio: "ignore", detached: true }).on("error", () => {}).unref();
}
