import { test } from "node:test";
import assert from "node:assert/strict";
import { assessSbxSecurity, parseSbxVersion } from "../src/backend/sbx-security.ts";

test("matches the inclusive lower and exclusive fixed bounds", () => {
  for (const version of ["0.43.0", "0.54.99"]) {
    assert.equal(assessSbxSecurity("sbx version v" + version, "linux").advisories[0]?.id, "CVE-2026-136998");
  }
  for (const version of ["0.42.0", "0.55.0", "0.100.0"]) {
    assert.equal(assessSbxSecurity(version, "linux").status, "no-known-match");
  }
});

test("handles simultaneous advisories and macOS scope", () => {
  assert.deepEqual(assessSbxSecurity("v0.37.0", "darwin").advisories.map(a => a.id), ["CVE-2026-77179", "CVE-2026-79994"]);
  assert.deepEqual(assessSbxSecurity("v0.37.0", "linux").advisories.map(a => a.id), ["CVE-2026-79994"]);
  assert.equal(assessSbxSecurity("0.28.0", "darwin").status, "affected");
  assert.equal(assessSbxSecurity("0.27.99", "darwin").status, "no-known-match");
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
