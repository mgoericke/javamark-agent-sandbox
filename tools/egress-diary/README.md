# Egress diary

Which hosts did a sandbox contact, and which of them are new? `egress-diary.py` reads `sbx policy log`, remembers
what it has seen per sandbox, and reports what happened since its last run:

```
$ python3 tools/egress-diary/egress-diary.py my-app
my-app: 14 hosts since 2026-12-19 21:04, 2 new
  new    allowed  registry.npmjs.org     (37 requests)
  new    blocked  telemetry.example.com  (3 requests)
         allowed  api.anthropic.com      (212 requests)
  ...
```

Needs Python 3.9+ and sbx. Without a sandbox name, it covers all sandboxes.

| Option | Effect |
| --- | --- |
| `--suggest` | Also print the allowed hosts as a network rule list: the starting point for a tighter allowlist |
| `--trap-domain <domain>` | Trap domain of the [honeytoken kit](../../kits/README.md#the-honeytoken-kit), may repeat. Default `corp.internal` |
| `--json` | Print the report as JSON |
| `--dry-run` | Don't remember this run |

The exit code is 2 when a host under a trap domain shows up, so scripts can react. State is kept in
`~/.config/agent-sandbox/egress-diary.json`.

## Running it automatically

In a project's `sbxenv.yaml`, let it run when the sandbox is removed with `sbx env rm`:

```yaml
lifecycle:
  preRemove:
    - name: Egress diary
      command: python3 ~/javamark-agent-sandbox/tools/egress-diary/egress-diary.py "$SBX_SANDBOX_NAME" --suggest
```

Or run it whenever you like, for example after each work session.

## Limits

- sbx keeps one log line per host and sandbox with a counter and the time of the last request. "Since the last run"
  therefore means hosts with a request after that time; the diary cannot tell how many requests happened since then,
  only the total.
- It sees hosts, not content: what was sent is not logged by sbx.
- The log covers what sbx's proxy saw. Hosts are written as the agent asked for them.
