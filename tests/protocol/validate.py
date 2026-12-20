#!/usr/bin/env python3
"""Validate Macroid protocol JSON Schemas and golden test vectors.

Uses the `jsonschema` package when installed (CI and local dev).
Falls back to a conservative required-field checker so the script still
runs in a bare Python environment, and always enforces SHA-256 /
byteLength clipboard invariants with the standard library.

Exit status is 0 only when every schema and vector passes.
"""

from __future__ import annotations

import base64
import hashlib
import json
import sys
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parents[2]
SCHEMA_DIR = ROOT / "protocol" / "schemas"
VECTOR_DIR = ROOT / "tests" / "protocol" / "vectors"
CONSTANTS_PATH = ROOT / "protocol" / "constants.json"

VALID_EXPECT = "valid"
SCHEMA_INVALID = "schema_invalid"
INVARIANT_INVALID = "invariant_invalid"
ALLOWED_EXPECT = {VALID_EXPECT, SCHEMA_INVALID, INVARIANT_INVALID}

CLIPBOARD_UPDATE = "clipboard.update"
CLIPBOARD_IMAGE = "clipboard.image"
FILE_DROP_CHUNK = "file.drop.chunk"
SCREEN_FRAME = "screen.frame"


def _eprint(msg: str) -> None:
    print(msg, file=sys.stderr)


def load_json(path: Path) -> Any:
    with path.open(encoding="utf-8") as handle:
        return json.load(handle)


def discover_schemas() -> dict[str, dict[str, Any]]:
    schemas: dict[str, dict[str, Any]] = {}
    for path in sorted(SCHEMA_DIR.glob("*.json")):
        document = load_json(path)
        if not isinstance(document, dict):
            raise SystemExit(f"schema {path.name} is not a JSON object")
        schemas[path.name] = document
        schemas[path.stem] = document
    if "envelope" not in schemas:
        raise SystemExit("missing required schema: envelope.json")
    return schemas


def discover_vectors() -> list[tuple[Path, dict[str, Any]]]:
    vectors: list[tuple[Path, dict[str, Any]]] = []
    for path in sorted(VECTOR_DIR.rglob("*.json")):
        vectors.append((path, load_json(path)))
    if not vectors:
        raise SystemExit(f"no test vectors found under {VECTOR_DIR}")
    return vectors


def try_jsonschema():
    """Return (validator_factory, error) using jsonschema if available."""
    try:
        from jsonschema import Draft202012Validator
        from jsonschema.exceptions import SchemaError, ValidationError
        from referencing import Registry, Resource
    except ImportError as exc:  # pragma: no cover - optional dependency
        return None, exc

    def factory(schemas: dict[str, dict[str, Any]]):
        resources = []
        seen_ids: set[str] = set()
        for schema in schemas.values():
            schema_id = schema.get("$id")
            if not schema_id or schema_id in seen_ids:
                continue
            seen_ids.add(schema_id)
            resources.append((schema_id, Resource.from_contents(schema)))
        registry = Registry().with_resources(resources)
        format_checker = Draft202012Validator.FORMAT_CHECKER

        def validate(schema: dict[str, Any], instance: Any) -> list[str]:
            validator = Draft202012Validator(
                schema,
                registry=registry,
                format_checker=format_checker,
            )
            return [
                f"{list(error.absolute_path) or ['<root>']}: {error.message}"
                for error in validator.iter_errors(instance)
            ]

        def check_schema(schema: dict[str, Any]) -> None:
            Draft202012Validator.check_schema(schema)

        return validate, check_schema, ValidationError, SchemaError

    return factory, None


def fallback_validate(schema: dict[str, Any], instance: Any) -> list[str]:
    """Minimal required-keys / additionalProperties checker."""
    errors: list[str] = []

    def walk(subschema: dict[str, Any], value: Any, path: str) -> None:
        expected_type = subschema.get("type")
        types = expected_type if isinstance(expected_type, list) else [expected_type]
        types = [item for item in types if item]
        if "const" in subschema and value != subschema["const"]:
            errors.append(f"{path}: expected const {subschema['const']!r}")
        if "enum" in subschema and value not in subschema["enum"]:
            errors.append(f"{path}: {value!r} not in enum")
        if types:
            python_types = {
                "object": dict,
                "array": list,
                "string": str,
                "integer": int,
                "boolean": bool,
                "null": type(None),
                "number": (int, float),
            }
            if value is not None or "null" not in types:
                if not any(isinstance(value, python_types.get(name, object)) for name in types):
                    # bool is a subclass of int
                    if not (isinstance(value, bool) and "boolean" in types):
                        if isinstance(value, bool) and "integer" in types:
                            errors.append(f"{path}: boolean is not integer")
                        elif not any(
                            name == "integer" and isinstance(value, int) and not isinstance(value, bool)
                            for name in types
                        ):
                            if not any(isinstance(value, python_types.get(name, tuple())) for name in types):
                                errors.append(f"{path}: expected type {expected_type}")
        if isinstance(value, dict) and subschema.get("type") == "object":
            required = subschema.get("required", [])
            for key in required:
                if key not in value:
                    errors.append(f"{path}: missing required property {key!r}")
            if subschema.get("additionalProperties") is False:
                allowed = set(subschema.get("properties", {}))
                for key in value:
                    if key not in allowed:
                        errors.append(f"{path}: additional property {key!r}")
            for key, child in subschema.get("properties", {}).items():
                if key in value:
                    walk(child, value[key], f"{path}.{key}" if path != "<root>" else key)
        if isinstance(value, str):
            pattern = subschema.get("pattern")
            if pattern:
                import re

                if re.fullmatch(pattern, value) is None:
                    errors.append(f"{path}: {value!r} does not match {pattern}")

    walk(schema, instance, "<root>")
    return errors


def _utf8_digest_errors(label: str, text: Any, byte_length: Any, sha256: Any) -> list[str]:
    errors: list[str] = []
    if not isinstance(text, str):
        return [f"{label}: value must be a string for invariant checks"]
    encoded = text.encode("utf-8")
    expected_len = len(encoded)
    expected_hash = hashlib.sha256(encoded).hexdigest()
    if byte_length != expected_len:
        errors.append(f"{label} byteLength {byte_length!r} != len(utf-8) {expected_len}")
    if sha256 != expected_hash:
        errors.append(f"{label} sha256 {sha256!r} != sha256(utf-8) {expected_hash}")
    return errors


def clipboard_invariants(payload: dict[str, Any]) -> list[str]:
    errors = _utf8_digest_errors(
        "clipboard.update",
        payload.get("text"),
        payload.get("byteLength"),
        payload.get("sha256"),
    )
    if "html" in payload or "htmlSha256" in payload or "htmlByteLength" in payload:
        errors.extend(
            _utf8_digest_errors(
                "html",
                payload.get("html"),
                payload.get("htmlByteLength"),
                payload.get("htmlSha256"),
            )
        )
    if "rtf" in payload or "rtfSha256" in payload or "rtfByteLength" in payload:
        errors.extend(
            _utf8_digest_errors(
                "rtf",
                payload.get("rtf"),
                payload.get("rtfByteLength"),
                payload.get("rtfSha256"),
            )
        )
    return errors


def clipboard_image_invariants(payload: dict[str, Any]) -> list[str]:
    errors: list[str] = []
    data = payload.get("data")
    if not isinstance(data, str):
        return ["clipboard.image: 'data' must be a Base64 string"]
    try:
        decoded = base64.b64decode(data, validate=True)
    except Exception:
        return ["clipboard.image: 'data' is not valid Base64"]
    expected_len = len(decoded)
    expected_hash = hashlib.sha256(decoded).hexdigest()
    if payload.get("chunkByteLength") != expected_len:
        errors.append(
            f"chunkByteLength {payload.get('chunkByteLength')!r} != decoded length {expected_len}"
        )
    if payload.get("chunkSha256") != expected_hash:
        errors.append(
            f"chunkSha256 {payload.get('chunkSha256')!r} != sha256(chunk) {expected_hash}"
        )
    chunk_count = payload.get("chunkCount")
    chunk_index = payload.get("chunkIndex")
    if isinstance(chunk_count, int) and isinstance(chunk_index, int) and chunk_index >= chunk_count:
        errors.append(f"chunkIndex {chunk_index} >= chunkCount {chunk_count}")
    if chunk_count == 1:
        if payload.get("sha256") != expected_hash:
            errors.append("single-chunk sha256 must equal chunkSha256")
        if payload.get("byteLength") != expected_len:
            errors.append("single-chunk byteLength must equal chunkByteLength")
    return errors


def extract_clipboard_payloads(schema_name: str, document: Any) -> list[tuple[str, dict[str, Any]]]:
    payloads: list[tuple[str, dict[str, Any]]] = []
    if not isinstance(document, dict):
        return payloads
    if schema_name in {CLIPBOARD_UPDATE, "clipboard.update.json"}:
        payloads.append((CLIPBOARD_UPDATE, document))
        return payloads
    if schema_name in {CLIPBOARD_IMAGE, "clipboard.image.json"}:
        payloads.append((CLIPBOARD_IMAGE, document))
        return payloads
    if schema_name in {"envelope", "envelope.json"}:
        payload = document.get("payload")
        if not isinstance(payload, dict):
            return payloads
        if document.get("type") == CLIPBOARD_UPDATE:
            payloads.append((CLIPBOARD_UPDATE, payload))
        elif document.get("type") == CLIPBOARD_IMAGE:
            payloads.append((CLIPBOARD_IMAGE, payload))
    return payloads


def file_drop_chunk_invariants(payload: dict[str, Any]) -> list[str]:
    import base64

    errors: list[str] = []
    data = payload.get("data")
    if not isinstance(data, str):
        return ["file.drop.chunk: 'data' must be a Base64 string for invariant checks"]
    try:
        raw = base64.b64decode(data, validate=True)
    except Exception:
        return ["file.drop.chunk: 'data' is not valid Base64"]
    expected_len = len(raw)
    expected_hash = hashlib.sha256(raw).hexdigest()
    actual_len = payload.get("byteLength")
    actual_hash = payload.get("sha256")
    if actual_len != expected_len:
        errors.append(
            f"byteLength {actual_len!r} != len(base64decode(data)) {expected_len}"
        )
    if actual_hash != expected_hash:
        errors.append(
            f"sha256 {actual_hash!r} != sha256(base64decode(data)) {expected_hash}"
        )
    return errors


def screen_frame_invariants(payload: dict[str, Any]) -> list[str]:
    errors: list[str] = []
    data = payload.get("data")
    if not isinstance(data, str):
        return ["screen.frame: 'data' must be a Base64 string"]
    try:
        decoded = base64.b64decode(data, validate=True)
    except Exception:
        return ["screen.frame: 'data' is not valid Base64"]
    expected_len = len(decoded)
    expected_hash = hashlib.sha256(decoded).hexdigest()
    if payload.get("byteLength") != expected_len:
        errors.append(
            f"byteLength {payload.get('byteLength')!r} != decoded length {expected_len}"
        )
    if payload.get("sha256") != expected_hash:
        errors.append(
            f"sha256 {payload.get('sha256')!r} != sha256(frame) {expected_hash}"
        )
    if decoded[:3] != b"\xff\xd8\xff":
        errors.append("screen.frame bytes must be a JPEG image")
    return errors


def extract_screen_frame_payloads(schema_name: str, document: Any) -> list[dict[str, Any]]:
    payloads: list[dict[str, Any]] = []
    if not isinstance(document, dict):
        return payloads
    if schema_name in {SCREEN_FRAME, "screen.frame.json"}:
        payloads.append(document)
        return payloads
    if schema_name in {"envelope", "envelope.json"}:
        if document.get("type") == SCREEN_FRAME and isinstance(document.get("payload"), dict):
            payloads.append(document["payload"])
    return payloads


def extract_file_drop_chunk_payloads(schema_name: str, document: Any) -> list[dict[str, Any]]:
    payloads: list[dict[str, Any]] = []
    if not isinstance(document, dict):
        return payloads
    if schema_name in {FILE_DROP_CHUNK, "file.drop.chunk.json"}:
        payloads.append(document)
        return payloads
    if schema_name in {"envelope", "envelope.json"}:
        if document.get("type") == FILE_DROP_CHUNK and isinstance(document.get("payload"), dict):
            payloads.append(document["payload"])
    return payloads


def validate_constants(constants: dict[str, Any]) -> list[str]:
    required = {
        "protocolVersion": 1,
        "defaultPort": 17490,
        "maxClipboardBytes": 1048576,
        "maxFrameBytes": 2621440,
        "maxFileDropBytes": 268435456,
        "fileDropChunkBytes": 262144,
        "maxFileDropChunkBytes": 524288,
        "wsPath": "/v1/ws",
        "healthPath": "/v1/health",
        "pairPath": "/v1/pair",
        "capabilitiesPath": "/v1/capabilities",
    }
    errors = []
    for key, expected in required.items():
        if constants.get(key) != expected:
            errors.append(f"constants.json: {key} expected {expected!r}, got {constants.get(key)!r}")
    return errors


def main() -> int:
    schemas = discover_schemas()
    vectors = discover_vectors()
    constants = load_json(CONSTANTS_PATH)

    factory, import_error = try_jsonschema()
    using_jsonschema = factory is not None
    if using_jsonschema:
        validate_schema_instance, check_schema, *_ = factory(schemas)
        print("validator: jsonschema Draft 2020-12")
    else:
        _eprint(
            f"warning: jsonschema not installed ({import_error}). "
            "Using fallback structural checks. Install via "
            "tests/protocol/requirements.txt for full validation."
        )
        print("validator: stdlib fallback")

        def validate_schema_instance(schema: dict[str, Any], instance: Any) -> list[str]:
            return fallback_validate(schema, instance)

        def check_schema(schema: dict[str, Any]) -> None:
            if "$schema" not in schema or "type" not in schema and "$defs" not in schema:
                raise ValueError("schema missing $schema")

    failures: list[str] = []

    print(f"\n== schemas ({SCHEMA_DIR.relative_to(ROOT)}) ==")
    for name in sorted({path.name for path in SCHEMA_DIR.glob("*.json")}):
        schema = schemas[name]
        try:
            check_schema(schema)
            if "$id" not in schema:
                failures.append(f"{name}: missing $id")
                print(f"  FAIL  {name} (missing $id)")
            else:
                print(f"  pass  {name}")
        except Exception as exc:  # noqa: BLE001 - surface schema errors
            failures.append(f"{name}: invalid meta-schema ({exc})")
            print(f"  FAIL  {name} ({exc})")

    const_errors = validate_constants(constants)
    if const_errors:
        for item in const_errors:
            failures.append(item)
            print(f"  FAIL  {item}")
    else:
        print("  pass  constants.json")

    print(f"\n== vectors ({VECTOR_DIR.relative_to(ROOT)}) ==")
    for path, vector in vectors:
        rel = path.relative_to(ROOT)
        try:
            vector_id = vector["id"]
            description = vector["description"]
            schema_name = vector["schema"]
            expect = vector["expect"]
            document = vector["document"]
        except KeyError as exc:
            failures.append(f"{rel}: missing field {exc}")
            print(f"  FAIL  {rel} missing field {exc}")
            continue

        if expect not in ALLOWED_EXPECT:
            failures.append(f"{rel}: unknown expect {expect!r}")
            print(f"  FAIL  {vector_id}: unknown expect {expect!r}")
            continue

        schema = schemas.get(schema_name)
        if schema is None:
            failures.append(f"{rel}: unknown schema {schema_name!r}")
            print(f"  FAIL  {vector_id}: unknown schema {schema_name!r}")
            continue

        schema_errors = validate_schema_instance(schema, document)
        invariant_errors: list[str] = []
        for kind, payload in extract_clipboard_payloads(schema_name, document):
            if kind == CLIPBOARD_IMAGE:
                invariant_errors.extend(clipboard_image_invariants(payload))
            else:
                invariant_errors.extend(clipboard_invariants(payload))
        for payload in extract_file_drop_chunk_payloads(schema_name, document):
            invariant_errors.extend(file_drop_chunk_invariants(payload))
        for payload in extract_screen_frame_payloads(schema_name, document):
            invariant_errors.extend(screen_frame_invariants(payload))

        # Nested envelope payloads should also match their type schema.
        nested_errors: list[str] = []
        if schema_name in {"envelope", "envelope.json"} and isinstance(document, dict):
            payload_schema = schemas.get(document.get("type", ""))
            if payload_schema is not None and isinstance(document.get("payload"), dict):
                nested_errors = validate_schema_instance(payload_schema, document["payload"])

        schema_ok = not schema_errors and not nested_errors
        invariants_ok = not invariant_errors

        passed = False
        detail = ""
        if expect == VALID_EXPECT:
            passed = schema_ok and invariants_ok
            if not passed:
                detail = "; ".join(schema_errors + nested_errors + invariant_errors)
        elif expect == SCHEMA_INVALID:
            passed = not schema_ok
            if not passed:
                detail = "expected schema failure, but document was valid"
        elif expect == INVARIANT_INVALID:
            passed = schema_ok and not invariants_ok
            if not passed:
                if not schema_ok:
                    detail = "expected invariant failure, but schema already failed: " + "; ".join(
                        schema_errors + nested_errors
                    )
                else:
                    detail = "expected hash/byteLength mismatch, but invariants passed"

        if passed:
            print(f"  pass  {vector_id}")
        else:
            failures.append(f"{vector_id}: {detail or description}")
            print(f"  FAIL  {vector_id}: {detail}")

    print()
    if failures:
        _eprint(f"{len(failures)} failure(s):")
        for item in failures:
            _eprint(f"  - {item}")
        return 1

    print(
        f"OK  {len(list(SCHEMA_DIR.glob('*.json')))} schemas, "
        f"{len(vectors)} vectors"
        + ("" if using_jsonschema else " (fallback mode)")
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
