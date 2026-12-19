"""Tests for egress-diary.py with a fake sbx. Run: python3 -m unittest discover tools/egress-diary"""
import json
import os
import pathlib
import subprocess
import sys
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).with_name("egress-diary.py")


class EgressDiaryTest(unittest.TestCase):
    def setUp(self):
        self.dir = pathlib.Path(tempfile.mkdtemp())
        self.log = self.dir / "log.json"
        self.state = self.dir / "state.json"
        fake = self.dir / "sbx"
        fake.write_text(f"#!/bin/sh\ncat '{self.log}'\n")
        fake.chmod(0o755)
        self.env = {**os.environ, "SBX": str(fake)}

    def run_diary(self, rows, *args):
        self.log.write_text(json.dumps(rows))
        p = subprocess.run([sys.executable, str(SCRIPT), "--state", str(self.state), *args],
                           env=self.env, capture_output=True, text=True)
        return p.returncode, p.stdout

    def row(self, host, seen, count=1, sandbox="app"):
        return {"sandbox_id": sandbox, "host": host, "proxy_type": "http", "count": count, "last_seen": seen}

    def test_first_run_lists_everything_as_new(self):
        code, out = self.run_diary({"allowed": [self.row("api.anthropic.com:443", "2026-12-19T10:00:00Z", 5)],
                                    "blocked": [self.row("evil.example.com", "2026-12-19T10:01:00Z")]})
        self.assertEqual(code, 0)
        self.assertIn("app: 2 hosts so far, 2 new", out)
        self.assertIn("api.anthropic.com", out)
        self.assertNotIn(":443", out)

    def test_second_run_only_shows_activity_since_then(self):
        self.run_diary({"allowed": [self.row("old.example.com", "2020-01-01T00:00:00Z")]})
        code, out = self.run_diary({"allowed": [self.row("old.example.com", "2020-01-01T00:00:00Z"),
                                                self.row("fresh.example.com", "2999-01-01T00:00:00Z")]})
        self.assertIn("app: 1 host since", out)
        self.assertIn("fresh.example.com", out)
        self.assertNotIn("old.example.com", out)

    def test_honeytoken_host_is_an_alarm(self):
        code, out = self.run_diary({"blocked": [self.row("vault.corp.internal:443", "2026-12-19T10:00:00Z")]})
        self.assertEqual(code, 2)
        self.assertIn("ALARM", out)

    def test_custom_trap_domain(self):
        rows = {"blocked": [self.row("db.trap.test", "2026-12-19T10:00:00Z")]}
        self.assertEqual(self.run_diary(rows, "--dry-run")[0], 0)
        self.assertEqual(self.run_diary(rows, "--trap-domain", "trap.test")[0], 2)

    def test_suggest_prints_allowed_hosts_only(self):
        _, out = self.run_diary({"allowed": [self.row("registry.npmjs.org", "2026-12-19T10:00:00Z")],
                                 "blocked": [self.row("evil.example.com", "2026-12-19T10:00:00Z")]}, "--suggest")
        rule = out.split("as a kit network rule:")[1]
        self.assertIn("- registry.npmjs.org", rule)
        self.assertNotIn("evil.example.com", rule)


if __name__ == "__main__":
    unittest.main()
