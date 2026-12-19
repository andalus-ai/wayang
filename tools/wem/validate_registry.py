#!/usr/bin/env python3
"""Validate the canonical WEM registry using only the Python standard library."""
from __future__ import annotations

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
REGISTRY = ROOT / "contracts/errors/registry.json"
SCHEMA = ROOT / "contracts/errors/schema/error-registry.schema.json"
CODE_RE = re.compile(r"^WYG-([A-Z]{3,8})-([0-9]{3,6})$")
MESSAGE_RE = re.compile(r"^errors\\.[a-zA-Z0-9_.-]+$")
CATEGORIES = {"VALIDATION", "AUTHENTICATION", "AUTHORIZATION", "NOT_FOUND", "CONFLICT",
              "BUSINESS", "INTEGRATION", "EXECUTION", "INFRASTRUCTURE", "INTERNAL"}
SEVERITIES = {"INFO", "WARNING", "ERROR", "CRITICAL"}
STATUSES = {"ACTIVE", "DEPRECATED", "RETIRED"}


def reject_duplicate_keys(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError(f"duplicate JSON object key: {key}")
        result[key] = value
    return result


def load(path):
    return json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=reject_duplicate_keys)


def require(condition, message):
    if not condition:
        raise ValueError(message)


def validate():
    schema = load(SCHEMA)
    registry = load(REGISTRY)
    require(schema.get("$schema") == "https://json-schema.org/draft/2020-12/schema",
            "schema must declare JSON Schema draft 2020-12")
    require(registry.get("registryVersion") == 1, "registryVersion must be 1 for initial registry")
    require(registry.get("codeFormat") == "WYG-{DOMAIN}-{NUMBER}", "unexpected code format")
    domains = registry.get("domains")
    codes = registry.get("codes")
    require(isinstance(domains, dict) and domains, "domains must be a non-empty object")
    require(isinstance(codes, dict) and codes, "codes must be a non-empty object")

    for domain, definition in domains.items():
        require(re.fullmatch(r"[A-Z]{3,8}", domain) is not None, f"invalid domain: {domain}")
        require(isinstance(definition, dict), f"domain {domain} must be an object")
        require(isinstance(definition.get("description"), str) and 8 <= len(definition["description"]) <= 240,
                f"domain {domain} needs a bounded description")
        require(isinstance(definition.get("owner"), str) and 3 <= len(definition["owner"]) <= 80,
                f"domain {domain} needs an owner")

    message_keys = set()
    for code, definition in codes.items():
        match = CODE_RE.fullmatch(code)
        require(match is not None, f"invalid code: {code}")
        require(isinstance(definition, dict), f"{code} definition must be an object")
        require(definition.get("domain") == match.group(1), f"{code} domain does not match its identifier")
        require(definition["domain"] in domains, f"{code} references an undeclared domain")
        meaning = definition.get("meaning")
        require(isinstance(meaning, str) and 12 <= len(meaning) <= 240, f"{code} needs a bounded meaning")
        require(definition.get("category") in CATEGORIES, f"{code} has an invalid category")
        require(definition.get("defaultSeverity") in SEVERITIES, f"{code} has an invalid severity")
        require(type(definition.get("defaultRetryable")) is bool, f"{code} retryability must be boolean")
        status = definition.get("defaultHttpStatus")
        require(type(status) is int and 400 <= status <= 599, f"{code} has an invalid default HTTP status")
        message_key = definition.get("messageKey")
        require(isinstance(message_key, str) and MESSAGE_RE.fullmatch(message_key),
                f"{code} has an invalid localization message key")
        require(message_key not in message_keys, f"duplicate localization message key: {message_key}")
        message_keys.add(message_key)
        require(isinstance(definition.get("owner"), str) and 3 <= len(definition["owner"]) <= 80,
                f"{code} needs an owner")
        require(definition.get("status") in STATUSES, f"{code} has an invalid lifecycle status")
        if "legacyAdapter" in definition:
            require(type(definition["legacyAdapter"]) is bool, f"{code} legacyAdapter must be boolean")
        replacement = definition.get("deprecationReplacement")
        if replacement is not None:
            require(CODE_RE.fullmatch(replacement) is not None, f"{code} has an invalid replacement code")
            require(replacement in codes, f"{code} replacement is not registered")
            require(definition["status"] in {"DEPRECATED", "RETIRED"},
                    f"{code} replacement requires deprecated or retired status")

    print(f"WEM registry valid: {len(domains)} domains, {len(codes)} codes (registry v{registry['registryVersion']})")


if __name__ == "__main__":
    try:
        validate()
    except (OSError, ValueError, KeyError, TypeError, json.JSONDecodeError) as exc:
        print(f"WEM registry validation failed: {exc}", file=sys.stderr)
        raise SystemExit(1)
