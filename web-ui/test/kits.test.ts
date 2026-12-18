import assert from "node:assert/strict";
import { chmod, mkdtemp, readFile, rm, symlink, writeFile } from "node:fs/promises";
import { homedir, tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import { envRunCommand } from "../src/access.ts";
import { SbxBackend, toKitInfo } from "../src/backend/sbx.ts";
import { encodeSetting, envTemplate, kitArgFlags, parseKitLine, readEnvFile, writeEnvFile } from "../src/kits.ts";

test("kit lines: source plus name=value arguments", () => {
  assert.deepEqual(parseKitLine(" docker.io/org/kit:1.0 region=eu url=https://x/?a=b "), {
    source: "docker.io/org/kit:1.0",
    args: { region: "eu", url: "https://x/?a=b" },
  });
  const git = "git+https://github.com/org/repo.git#ref=v1.0&dir=mixins/foo";
  assert.deepEqual(parseKitLine(git), { source: git, args: {} });
  assert.equal(parseKitLine("~/my kits/tool v=1").source, `${homedir()}/my kits/tool`);
});

test("kit sources that sbx would misread are refused", () => {
  for (const bad of ["", "--cloud", "a,b", "./kit", "../kit", "https://example.com/kit", "two words"]) {
    assert.throws(() => parseKitLine(bad), bad);
  }
});

test("arguments are bound to the kit's own name", async () => {
  const info = (source: string) => toKitInfo(source, { name: "real-name", kind: "mixin" });
  const flags = await kitArgFlags([{ source: "a", args: {} }, { source: "b", args: { v: "1" } }], async (k) => info(k.source));
  assert.deepEqual(flags, ["--kit-arg", "real-name.v=1"]);
});

test("settings are validated and encoded for sbx", () => {
  assert.equal(encodeSetting("kit.allowedSources", ["docker.io/ ", "", "docker.io/", "ghcr.io/org/"]), '["docker.io/","ghcr.io/org/"]');
  assert.equal(encodeSetting("kit.requireSignature", true), "true");
  assert.equal(encodeSetting("platform.images.registryMirror", "registry.example.com:5000/hub"), "registry.example.com:5000/hub");
  assert.throws(() => encodeSetting("kit.requireSignature", "yes"));
  assert.throws(() => encodeSetting("kit.allowedSources", ["https://ghcr.io/org/"]));
  assert.throws(() => encodeSetting("kit.trustedSigners", [{ identity: "a@example.com" }]));
  for (const bad of ["", "https://registry.example.com", "--help"]) assert.throws(() => encodeSetting("platform.images.registryMirror", bad), bad);
});

test("environment file: create, edit, detect conflicts, never follow links", async () => {
  const dir = await mkdtemp(join(tmpdir(), "envfile-"));
  try {
    assert.equal((await readEnvFile(dir)).exists, false);
    const content = envTemplate("demo", "claude", [{ source: "docker.io/org/kit:1", args: { v: 'a"b' } }]);
    assert.match(content, /- source: "docker.io\/org\/kit:1"\n    args:\n      "v": "a\\"b"/);
    await writeEnvFile(dir, content, null);
    await assert.rejects(writeEnvFile(dir, "x", null), /changed in the meantime/);
    await writeEnvFile(dir, "short", content);
    assert.equal((await readEnvFile(dir)).content, "short");

    await rm(join(dir, "sbxenv.yaml"));
    await writeFile(join(dir, "victim"), "keep");
    await symlink(join(dir, "victim"), join(dir, "sbxenv.yaml"));
    await assert.rejects(readEnvFile(dir), /regular file/);
    await assert.rejects(writeEnvFile(dir, "x", "keep"), /regular file/);
    assert.equal(await readFile(join(dir, "victim"), "utf8"), "keep");
  } finally {
    await rm(dir, { recursive: true });
  }
});

test("the terminal command quotes the folder", () => {
  assert.equal(envRunCommand("/Users/me/it's $(x)"), `cd '/Users/me/it'\\''s $(x)' && sbx env run`);
});

test("create passes kits, arguments and the agent kit to sbx", async () => {
  const dir = await mkdtemp(join(homedir(), "agent-sandbox-test-"));
  const log = join(dir, "log");
  const bin = join(dir, "sbx");
  // Fake sbx: records its arguments, answers the JSON calls.
  await writeFile(bin, `#!/bin/sh
echo "$*" >> '${log}'
case "$1 $2" in
  "ls "*) if grep -q '^create' '${log}'; then echo '[{"name":"demo","agent":"x","status":"stopped","created_at":""}]'; else echo '[]'; fi ;;
  "mcp ls") echo '[]' ;;
  "kit inspect") echo '{"name":"tool","kind":"mixin"}' ;;
esac
`);
  await chmod(bin, 0o755);
  try {
    await new SbxBackend(bin).createSandbox({
      name: "demo", agent: "codex", projectPath: dir, secrets: [], startNow: true,
      kits: [parseKitLine("docker.io/org/tool:1 v=2"), parseKitLine("docker.io/org/other:1")],
      agentKit: parseKitLine("docker.io/org/agent:1"),
    });
    const create = (await readFile(log, "utf8")).split("\n").find((l) => l.startsWith("create"));
    assert.equal(create, `create --name demo --static-mcp none --kit docker.io/org/tool:1 --kit docker.io/org/other:1 --kit-arg tool.v=2 docker.io/org/agent:1 ${dir} --no-input`);
  } finally {
    await rm(dir, { recursive: true });
  }
});
