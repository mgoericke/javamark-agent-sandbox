import assert from "node:assert/strict";
import { chmod, mkdtemp, readFile, rm, writeFile } from "node:fs/promises";
import { homedir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import { envRunCommand } from "../src/access.ts";
import { SbxBackend } from "../src/backend/sbx.ts";
import { envStart, parsePlan } from "../src/envstart.ts";

// Text as printed by sbx 0.57.0. The plugin's test reads the same files.
const fixture = (name: string) => readFile(new URL(`./env-plan/${name}`, import.meta.url), "utf8");
const FILE = "/w/app/sbxenv.yaml";
const inspect = async () => JSON.parse(await fixture("inspect.json"));

test("a new sandbox: everything the file sets up", async () => {
  const full = await fixture("declared.txt");
  const s = envStart(FILE, full, full, null);
  assert.ok(s.exists && s.ok);
  assert.equal(s.agent, "claude");
  assert.deepEqual(s.kits, ["docker.io/sbx/claude-sessions:latest", "/w/kits/java"]);
  assert.deepEqual(s.folders, ["/w/app", "/w/extra at /workspace/x (read-only)"]);
  assert.deepEqual(s.ports, ["8080", "8081 (on your Mac: 18099)"]);
  assert.deepEqual(s.options, ["memory: 4g"]);
  // The command's own dash must survive, it is not a note from sbx.
  assert.deepEqual(s.hostCommands, ["initialize: echo a — b", "postCreate: echo post", "preRemove: echo pre", "github: echo dummy"]);
  assert.equal(s.sandbox, undefined);
});

test("an existing sandbox: what is not active yet", async () => {
  const s = envStart(FILE, await fixture("declared.txt"), await fixture("changed.txt"), await inspect());
  assert.ok(s.exists && s.ok && s.sandbox);
  assert.equal(s.name, "web-app");
  assert.deepEqual(s.sandbox.differences, [
    "Kit /w/kits/java", "Without kit docker.io/sbx/playwright:latest", "Folder /w/extra at /workspace/x (read-only)",
    "memory: 4g", "Secret github", "Port 8080", "Port 8081 (on your Mac: 18099)", "postCreate: echo post",
  ]);
});

test("differences stay visible when sbx no longer reports them", async () => {
  const quiet = "ENVIRONMENT\n  Name:  web-app\n\n  0 to add · 0 to change · 0 to destroy\n";
  const s = envStart(FILE, await fixture("declared.txt"), quiet, await inspect());
  assert.ok(s.exists && s.ok && s.sandbox);
  assert.deepEqual(s.sandbox.differences, [
    "Kit /w/kits/java", "Without kit docker.io/sbx/playwright:latest", "Folder /w/extra at /workspace/x (read-only)",
  ]);
});

test("a changed agent is shown, the same agent as a kit is not", async () => {
  const plan = (agent: string) => `SANDBOX\n  + x\n      agent: ${agent}\n\nWORKSPACES\n  ! /w/app — present, not recorded as applied, needs your approval\n`;
  const box = { agent: "claude", kits: ["docker.io/sbx/claude@sha256:ab"], workspace: "/w/app", host_mounts: [{ container_target: "/w/app", host_path: "/w/app" }] };
  const diff = (agent: string) => {
    const s = envStart(FILE, plan(agent), "", box);
    return s.exists && s.ok && s.sandbox?.differences;
  };
  assert.deepEqual(diff("opencode"), ["Agent opencode (the sandbox has claude)"]);
  assert.deepEqual(diff("docker.io/sbx/claude:latest"), []);
});

test("a sandbox of another folder is a conflict, never a match", async () => {
  const s = envStart(FILE, await fixture("declared.txt"), await fixture("changed.txt"), { ...(await inspect()), workspace: "/w/other" });
  assert.ok(s.exists && s.ok);
  assert.equal(s.conflict, "/w/other");
  assert.equal(s.sandbox, undefined);
});

test("the closing lines of a plan are not items", async () => {
  assert.ok(parsePlan(await fixture("declared.txt")).every((i) => !i.title.includes("this plan runs")));
});

test("recreating removes first and stops if the user declines", () => {
  assert.equal(envRunCommand("/w/my app", "web-app"), "cd '/w/my app' && sbx stop web-app && sbx env rm && sbx env run");
  assert.throws(() => envRunCommand("/w/app", "x; rm -rf ~"));
});

test("IDE access waits for the new sandbox, not the one being replaced", async () => {
  const dir = await mkdtemp(join(homedir(), "agent-sandbox-test-"));
  const log = join(dir, "log");
  const bin = join(dir, "sbx");
  // Fake sbx: the old sandbox on the first two listings, then the new one while it is created, then running.
  await writeFile(bin, `#!/bin/sh
echo "$*" >> '${log}'
case "$1 $2" in
  "mcp ls") echo '[{"name":"idea-safe"}]' ;;
  "ls "*) case $(grep -c '^ls' '${log}') in
    1|2) echo '[{"name":"demo","id":"old","status":"running"}]' ;;
    3) echo '[{"name":"demo","id":"new","status":"stopped"}]' ;;
    *) echo '[{"name":"demo","id":"new","status":"running"}]' ;;
  esac ;;
esac
`);
  await chmod(bin, 0o755);
  const alive = setInterval(() => {}, 1000); // the wait itself does not keep the process running
  try {
    await new SbxBackend(bin).loadIdeAccess("demo", true);
    const calls = (await readFile(log, "utf8")).trim().split("\n");
    assert.equal(calls.filter((c) => c.startsWith("ls")).length, 4);
    assert.equal(calls.at(-1), "mcp load idea-safe --sandbox demo --no-input");
  } finally {
    clearInterval(alive);
    await rm(dir, { recursive: true });
  }
});
