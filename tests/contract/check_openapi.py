"""M0 OpenAPI contract gate.

Checks that the contract parses, all local $ref targets resolve, every
operation has an operationId/tag/summary, and operationIds stay unique.
Run from the repository root: python tests/contract/check_openapi.py
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parents[2]
CONTRACT = ROOT / "contracts" / "openapi.yaml"
MIN_OPERATIONS = 46
HTTP_METHODS = {"get", "post", "put", "patch", "delete", "head", "options"}
OPERATION_ID = re.compile(r"^[a-z][A-Za-z0-9]*\.[a-z][A-Za-z0-9]*$")


def fail(message: str) -> None:
    print(f"FAIL: {message}", file=sys.stderr)
    raise SystemExit(1)


def walk_refs(node: object, refs: list[str]) -> None:
    if isinstance(node, dict):
        for key, value in node.items():
            if key == "$ref" and isinstance(value, str):
                refs.append(value)
            walk_refs(value, refs)
    elif isinstance(node, list):
        for item in node:
            walk_refs(item, refs)


def resolve(document: dict, ref: str) -> object:
    current: object = document
    for part in ref[2:].split("/"):
        if not isinstance(current, dict) or part not in current:
            raise KeyError(part)
        current = current[part]
    return current


def main() -> None:
    if not CONTRACT.exists():
        fail(f"contract not found: {CONTRACT}")

    document = yaml.safe_load(CONTRACT.read_text(encoding="utf-8"))
    if not isinstance(document, dict):
        fail("contract root must be a mapping")
    if not str(document.get("openapi", "")).startswith("3.0"):
        fail("openapi must be 3.0.x")

    paths = document.get("paths")
    if not isinstance(paths, dict):
        fail("paths must be a mapping")

    operations: list[tuple[str, str, dict]] = []
    for path, path_item in paths.items():
        if not isinstance(path_item, dict):
            fail(f"path item is not a mapping: {path}")
        for method, operation in path_item.items():
            if method in HTTP_METHODS:
                if not isinstance(operation, dict):
                    fail(f"operation is not a mapping: {method.upper()} {path}")
                operations.append((method, path, operation))

    if len(operations) < MIN_OPERATIONS:
        fail(f"expected at least {MIN_OPERATIONS} operations, found {len(operations)}")

    seen: set[str] = set()
    for method, path, operation in operations:
        operation_id = operation.get("operationId")
        if not isinstance(operation_id, str) or not operation_id:
            fail(f"missing operationId: {method.upper()} {path}")
        if not OPERATION_ID.match(operation_id):
            fail(f"invalid operationId: {operation_id}")
        if operation_id in seen:
            fail(f"duplicate operationId: {operation_id}")
        seen.add(operation_id)
        if not operation.get("tags"):
            fail(f"missing tags: {operation_id}")
        if not operation.get("summary"):
            fail(f"missing summary: {operation_id}")
        if not operation.get("responses"):
            fail(f"missing responses: {operation_id}")

    refs: list[str] = []
    walk_refs(document, refs)
    missing: set[str] = set()
    for ref in refs:
        if not ref.startswith("#/"):
            fail(f"only local refs are allowed: {ref}")
        try:
            resolve(document, ref)
        except KeyError:
            missing.add(ref)
    if missing:
        fail(f"unresolved refs: {', '.join(sorted(missing))}")

    print(
        f"OK: {len(paths)} paths, {len(operations)} operations, "
        f"{len(seen)} unique operationIds, {len(refs)} refs resolved"
    )


if __name__ == "__main__":
    main()
