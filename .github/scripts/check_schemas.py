#!/usr/bin/env python3
"""Checks the bundled JSON schemas against real files.

- The repository's own sbxenv.yaml, every sbxenv.yaml in kits/examples and every file in the plugin's
  test fixtures under sbxenv/valid must pass the sbxenv schema.
- Every file under sbxenv/invalid must fail it (one known mistake each).
- Every kit descriptor in kits/ must pass Docker's kit schema.

Needs: pip install jsonschema pyyaml
"""
import json
import pathlib
import sys

import yaml
from jsonschema import Draft7Validator
from referencing import Registry, Resource

ROOT = pathlib.Path(__file__).resolve().parents[2]
SCHEMAS = ROOT / "intellij-plugin/src/main/resources/schemas"
FIXTURES = ROOT / "intellij-plugin/src/test/resources/sbxenv"


def validator(schema_path: pathlib.Path) -> Draft7Validator:
    def retrieve(uri: str) -> Resource:
        return Resource.from_contents(json.loads((schema_path.parent / uri).resolve().read_text()))

    schema = json.loads(schema_path.read_text())
    Draft7Validator.check_schema(schema)
    return Draft7Validator(schema, registry=Registry(retrieve=retrieve))


def errors(v: Draft7Validator, path: pathlib.Path) -> list[str]:
    doc = yaml.safe_load(path.read_text())
    return [f"{'/'.join(map(str, e.absolute_path)) or '<root>'}: {e.message}" for e in v.iter_errors(doc)]


def main() -> int:
    failed = 0
    env = validator(SCHEMAS / "sbxenv.schema.json")
    kit = validator(SCHEMAS / "sandbox-kit/kit.schema.json")

    must_pass = [(env, ROOT / "sbxenv.yaml")]
    must_pass += [(env, p) for p in sorted((ROOT / "kits").rglob("sbxenv.yaml"))]
    must_pass += [(env, p) for p in sorted((FIXTURES / "valid").glob("*.yaml"))]
    must_pass += [
        (kit, p)
        for p in sorted((ROOT / "kits").rglob("*.yaml"))
        if p.read_text().startswith("# syntax=docker/sandbox-kit")
    ]
    for v, p in must_pass:
        errs = errors(v, p)
        status = "ok  " if not errs else "FAIL"
        print(f"{status} {p.relative_to(ROOT)}")
        for e in errs[:10]:
            print(f"       {e}")
        failed += bool(errs)

    for p in sorted((FIXTURES / "invalid").glob("*.yaml")):
        errs = errors(env, p)
        print(f"{'ok  ' if errs else 'FAIL'} {p.relative_to(ROOT)} (must be rejected)")
        failed += not errs

    print(f"{failed} problem(s)")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
