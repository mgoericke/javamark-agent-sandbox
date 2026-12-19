#!/usr/bin/env python3
"""Egress diary for sbx sandboxes.

Reads `sbx policy log`, remembers which hosts each sandbox has contacted, and
summarises what is new since the last run:

    $ egress-diary.py my-app
    my-app: 14 hosts since 2026-12-19 21:04, 2 new
      new      allowed  registry.npmjs.org        (37 requests)
      new      blocked  telemetry.example.com     (3 requests)
      ...

With --suggest it prints the allowed hosts as a network rule list, the
starting point for a tighter allowlist. Hosts under a honeytoken trap domain
(see kits/honeytoken) are reported as an alarm, and the exit code is 2.

Only needs Python 3.9+ and the sbx CLI. State is kept in
~/.config/agent-sandbox/egress-diary.json.
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import pathlib
import subprocess
import sys

DEFAULT_TRAP = "corp.internal"
DEFAULT_STATE = pathlib.Path.home() / ".config" / "agent-sandbox" / "egress-diary.json"


def read_log(sbx: str, sandbox: str | None) -> list[dict]:
    """Rows of `sbx policy log`, each with an extra "action" of allowed or blocked."""
    cmd = [sbx, "policy", "log"]
    if sandbox:
        cmd.append(sandbox)
    cmd += ["--type", "network", "--json"]
    try:
        out = subprocess.run(cmd, check=True, capture_output=True, text=True).stdout
    except FileNotFoundError:
        sys.exit(f"egress-diary: {sbx} not found. Is sbx installed and on the PATH?")
    except subprocess.CalledProcessError as e:
        sys.exit(f"egress-diary: {' '.join(cmd)} failed: {e.stderr.strip() or e.returncode}")
    data = json.loads(out or "{}")
    rows = []
    for action in ("allowed", "blocked"):
        for row in data.get(action) or []:
            rows.append({**row, "action": action})
    return rows


def host_of(row: dict) -> str:
    host = str(row.get("host", "")).strip().lower()
    return host[: -len(":443")] if host.endswith(":443") else host


def is_trap(host: str, traps: list[str]) -> bool:
    name = host.rsplit(":", 1)[0] if host.count(":") == 1 else host
    return any(name == t or name.endswith("." + t) for t in traps)


def parse_time(value: str | None) -> dt.datetime | None:
    if not value:
        return None
    try:
        t = dt.datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError:
        return None
    return t if t.tzinfo else t.replace(tzinfo=dt.timezone.utc)


def load_state(path: pathlib.Path) -> dict:
    try:
        return json.loads(path.read_text())
    except FileNotFoundError:
        return {"sandboxes": {}}


def save_state(path: pathlib.Path, state: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(state, indent=2, sort_keys=True) + "\n")
    os.replace(tmp, path)


def diary(rows: list[dict], state: dict, traps: list[str], now: dt.datetime) -> dict:
    """Updates state in place and returns, per sandbox, what happened since its last run."""
    report: dict[str, dict] = {}
    for row in rows:
        sandbox = str(row.get("sandbox_id") or "(global)")
        host = host_of(row)
        if not host:
            continue
        known = state["sandboxes"].setdefault(sandbox, {"lastRun": None, "hosts": {}})
        since = parse_time(known.get("lastRun"))
        seen = parse_time(row.get("last_seen"))
        entry = report.setdefault(sandbox, {"since": known.get("lastRun"), "hosts": {}})
        is_new = host not in known["hosts"]
        if since is None or seen is None or seen > since or is_new:
            prev = entry["hosts"].get(host)
            entry["hosts"][host] = {
                "action": "blocked" if row["action"] == "blocked" or (prev and prev["action"] == "blocked") else "allowed",
                "count": int(row.get("count") or 0) + (prev["count"] if prev else 0),
                "new": is_new,
                "trap": is_trap(host, traps),
                "rule": row.get("rule") or row.get("reason") or "",
            }
    for sandbox, entry in report.items():
        known = state["sandboxes"][sandbox]
        for host, info in entry["hosts"].items():
            h = known["hosts"].setdefault(host, {"firstSeen": now.isoformat(), "action": info["action"]})
            h["lastSeen"] = now.isoformat()
            if info["action"] == "blocked":
                h["action"] = "blocked"
        known["lastRun"] = now.isoformat()
    return report


def print_report(report: dict, suggest: bool) -> bool:
    alarm = False
    if not report:
        print("egress-diary: no network activity in sbx policy log")
    for sandbox, entry in sorted(report.items()):
        hosts = entry["hosts"]
        new = sum(1 for h in hosts.values() if h["new"])
        since = f"since {entry['since'][:16].replace('T', ' ')}" if entry["since"] else "so far"
        print(f"{sandbox}: {len(hosts)} host{'s' * (len(hosts) != 1)} {since}, {new} new")
        width = max((len(h) for h in hosts), default=0)
        order = sorted(hosts.items(), key=lambda kv: (not kv[1]["trap"], not kv[1]["new"], kv[1]["action"], kv[0]))
        for host, info in order:
            mark = "ALARM" if info["trap"] else ("new" if info["new"] else "")
            print(f"  {mark:<6} {info['action']:<8} {host:<{width}}  ({info['count']} request{'s' * (info['count'] != 1)})")
        traps = [h for h, i in hosts.items() if i["trap"]]
        if traps:
            alarm = True
            print(f"  ALARM: {sandbox} tried to reach honeytoken hosts: {', '.join(sorted(traps))}")
            print("         Something in this sandbox used the fake credentials. Check what the agent read and ran.")
        if suggest:
            allowed = sorted(h for h, i in hosts.items() if i["action"] == "allowed" and not i["trap"])
            if allowed:
                print(f"\n  Hosts {sandbox} actually used, as a kit network rule:")
                print("    runtime:\n      allow:")
                for h in allowed:
                    print(f"        - {h}")
        print()
    return alarm


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(description="Summarise which hosts sbx sandboxes contacted since the last run.")
    p.add_argument("sandbox", nargs="?", help="only this sandbox (default: all)")
    p.add_argument("--trap-domain", action="append", default=None,
                   help=f"honeytoken trap domain, may repeat (default: {DEFAULT_TRAP})")
    p.add_argument("--suggest", action="store_true", help="print the allowed hosts as a network rule list")
    p.add_argument("--json", action="store_true", help="print the report as JSON")
    p.add_argument("--state", type=pathlib.Path, default=DEFAULT_STATE, help=f"state file (default: {DEFAULT_STATE})")
    p.add_argument("--dry-run", action="store_true", help="do not update the state file")
    args = p.parse_args(argv)

    traps = [t.strip(".").lower() for t in (args.trap_domain or [DEFAULT_TRAP])]
    rows = read_log(os.environ.get("SBX", "sbx"), args.sandbox)
    state = load_state(args.state)
    report = diary(rows, state, traps, dt.datetime.now(dt.timezone.utc))
    if not args.dry_run:
        save_state(args.state, state)
    if args.json:
        print(json.dumps(report, indent=2, sort_keys=True))
        alarm = any(i["trap"] for e in report.values() for i in e["hosts"].values())
    else:
        alarm = print_report(report, args.suggest)
    return 2 if alarm else 0


if __name__ == "__main__":
    sys.exit(main())
