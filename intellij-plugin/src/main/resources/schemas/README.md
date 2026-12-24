# JSON schemas

The plugin registers these schemas for IntelliJ's YAML editor (see `SandboxSchemaProviderFactory`).

| File | Used for | Source |
| --- | --- | --- |
| `sbxenv.schema.json` | `sbxenv.yaml`, `~/.sbxenv.yaml`, `*.sbxenv.yaml` | Written for this project. Docker publishes no JSON schema for environment files. It follows the [sbx docs](https://docs.docker.com/ai/sandboxes/configuration/environment-files/) and [`skills/sbxenv/REFERENCE.md`](https://github.com/docker/sandbox-kit-spec/blob/main/skills/sbxenv/REFERENCE.md) in Docker's kit spec repository. |
| `sandbox-kit/` | Kit descriptors (YAML files whose first line is `# syntax=docker/sandbox-kit…`) | Docker's official schema, copied unchanged from [`docker/sandbox-kit-spec/schema`](https://github.com/docker/sandbox-kit-spec/tree/main/schema) at commit `a09a310` (Apache-2.0, see `NOTICE`). |

sbx decodes strictly, so both schemas reject unknown keys. Numbers and booleans in `sbxenv.schema.json` also accept a
`${{ … }}` substitution, because sbx fills those in before it reads the value.

## Updating

- **Kit schema:** copy `schema/` from `docker/sandbox-kit-spec` over `sandbox-kit/` and update the commit above.
- **sbxenv schema:** compare with the sbx docs and `REFERENCE.md`, then edit by hand. Add a fixture for each new field
  to `src/test/resources/sbxenv/valid/all-fields.yaml`, and one for each new rule to `src/test/resources/sbxenv/invalid/`.

`python .github/scripts/check_schemas.py` (needs `pip install jsonschema pyyaml`) checks both schemas against the
fixtures and every `sbxenv.yaml` and kit in `kits/`. CI runs it when any of these change.
