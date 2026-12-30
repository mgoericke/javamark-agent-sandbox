import { test } from "node:test";
import assert from "node:assert/strict";
import { assessSbxSecurity, parseSbxVersion } from "../src/backend/sbx-security.ts";
import catalog from "../src/backend/sbx-advisories.json" with { type: "json" };

test("matches the inclusive lower and exclusive fixed bounds", () => {
  const kitLeak = (version: string) =>
    assessSbxSecurity("sbx version v" + version, "linux").advisories.some((a) => a.id === "CVE-2026-136998");
  assert.deepEqual(["0.42.99", "0.43.0", "0.54.99", "0.55.0"].map(kitLeak), [false, true, true, false]);
  for (const version of ["0.55.0", "0.100.0"]) {
    assert.equal(assessSbxSecurity(version, "linux").status, "no-known-match");
  }
});

test("handles simultaneous advisories and macOS scope", () => {
  const macOnly = (version: string, platform: string) =>
    assessSbxSecurity(version, platform).advisories.some((a) => a.id === "CVE-2026-77179");
  assert.equal(assessSbxSecurity("v0.37.0", "darwin").advisories.length, 12);
  assert.deepEqual([macOnly("0.27.99", "darwin"), macOnly("0.28.0", "darwin"), macOnly("0.28.0", "linux")], [false, true, false]);
});

test("recommends a version that no other advisory affects", () => {
  // The fixes for 0.42.0 end at 0.55.0, not at the first fixed version.
  for (const version of ["0.1.0", "0.37.0", "0.42.0", "0.54.0"]) {
    const { status, upgradeTo } = assessSbxSecurity(version, "darwin");
    assert.deepEqual([version, status, upgradeTo], [version, "affected", "0.55.0"]);
    assert.equal(assessSbxSecurity(upgradeTo!, "darwin").status, "no-known-match");
  }
  assert.equal(assessSbxSecurity("0.55.0", "darwin").upgradeTo, undefined);
});

test("reads the output of a CI-built sbx", () => {
  const output = "sbx version v0.57.0 9d19048e5ee8fb0caeefbb564ec858260a6ce6dc (build 49776327632.1)\n";
  assert.equal(parseSbxVersion(output), "0.57.0");
  assert.equal(assessSbxSecurity(output, "darwin").status, "no-known-match");
});

test("every catalog entry has a usable range", () => {
  assert.equal(new Set(catalog.advisories.map((a) => a.id)).size, catalog.advisories.length);
  for (const a of catalog.advisories) {
    assert.ok(parseSbxVersion(a.introduced) && parseSbxVersion(a.fixed), a.id);
    // Affected at its first version, on a platform it names.
    assert.ok(assessSbxSecurity(a.introduced, a.platforms[0] ?? "linux").advisories.some((m) => m.id === a.id), a.id);
  }
});

test("unknown, malformed and prerelease versions are not assessed as clean", () => {
  for (const output of ["", "not installed", "v0.55.0-rc.1", "v0.55.0.1", "v00.55.0", "v999999999999.0.0"]) {
    assert.equal(parseSbxVersion(output), undefined);
    assert.equal(assessSbxSecurity(output, "linux").status, "unknown");
  }
  assert.equal(assessSbxSecurity("v0.55.0", "unknown").status, "unknown");
});

test("info and the overview security check share a single version probe", async (t) => {
  if (process.platform === "win32") return t.skip("POSIX fake CLI");
  const { mkdtemp, writeFile, readFile, rm } = await import("node:fs/promises");
  const { tmpdir } = await import("node:os");
  const { join } = await import("node:path");
  const { SbxBackend } = await import("../src/backend/sbx.ts");
  const dir = await mkdtemp(join(tmpdir(), "sbx-security-"));
  t.after(() => rm(dir, { recursive: true, force: true }));
  const bin = join(dir, "sbx");
  await writeFile(bin, '#!/bin/sh\ncase "$1" in\nversion) echo v0.54.0; echo version >> "$0.calls";;\nls) echo "[]";;\n*) exit 1;;\nesac\n', { mode: 0o700 });
  const backend = new SbxBackend(bin);
  const [info, status] = await Promise.all([backend.info(), backend.securityStatus()]);
  assert.equal(info.available, true);
  assert.deepEqual(info.security, status);
  assert.equal(status.status, "affected");
  assert.equal(await readFile(bin + ".calls", "utf8"), "version\n");
  const unavailable = new SbxBackend(join(dir, "missing"));
  assert.equal((await unavailable.info()).available, false);
  assert.equal((await unavailable.securityStatus()).status, "unknown");
});
