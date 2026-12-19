import assert from "node:assert/strict";
import { test } from "node:test";
import { findSbx, sbxMissingHint } from "../src/backend/sbx-bin.ts";

const has = (...paths: string[]) => (p: string) => paths.includes(p);

test("windows: winget install is found even with a stale PATH", () => {
  const exe = "C:\\Users\\me\\AppData\\Local\\DockerSandboxes\\bin\\sbx.exe";
  const env = { LOCALAPPDATA: "C:\\Users\\me\\AppData\\Local", Path: "C:\\Windows" };
  assert.equal(findSbx({ platform: "win32", env, home: "C:\\Users\\me", isExecutable: has(exe) }), exe);
});

test("windows: PATH is searched for sbx.exe, not sbx", () => {
  const env = { Path: "C:\\a;\"C:\\Program Files\\tools\";" };
  const isExecutable = has("C:\\Program Files\\tools\\sbx", "C:\\Program Files\\tools\\sbx.exe");
  assert.equal(findSbx({ platform: "win32", env, home: "C:\\Users\\me", isExecutable }), "C:\\Program Files\\tools\\sbx.exe");
});

test("SBX_BIN may be the file or its folder", () => {
  const exe = "D:\\tools\\sbx.exe";
  assert.equal(findSbx({ platform: "win32", env: { SBX_BIN: "D:\\tools" }, home: "C:\\Users\\me", isExecutable: has(exe) }), exe);
  assert.equal(findSbx({ platform: "win32", env: { SBX_BIN: "D:\\tools\\sbx" }, home: "C:\\Users\\me", isExecutable: has(exe) }), exe);
  assert.equal(findSbx({ platform: "darwin", env: { SBX_BIN: "/x/sbx" }, home: "/Users/me", isExecutable: has() }), "/x/sbx");
});

test("macOS: Homebrew first, then PATH, else plain sbx", () => {
  assert.equal(findSbx({ platform: "darwin", env: { PATH: "/y" }, home: "/Users/me", isExecutable: has("/opt/homebrew/bin/sbx", "/y/sbx") }), "/opt/homebrew/bin/sbx");
  assert.equal(findSbx({ platform: "darwin", env: { PATH: "/a:/y" }, home: "/Users/me", isExecutable: has("/y/sbx") }), "/y/sbx");
  assert.equal(findSbx({ platform: "darwin", env: { PATH: "/y" }, home: "/Users/me", isExecutable: has() }), "sbx");
});

test("hints name the right install command", () => {
  assert.match(sbxMissingHint("sbx", "win32"), /winget install Docker\.sbx/);
  assert.match(sbxMissingHint("sbx", "darwin"), /brew/);
  assert.match(sbxMissingHint("D:\\x\\sbx.exe", "win32"), /SBX_BIN/);
});
