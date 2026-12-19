#!/usr/bin/env python3
"""Generate deterministic Java and Dart WEM catalogs from the canonical registry."""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
REGISTRY = ROOT / "contracts/errors/registry.json"
JAVA = ROOT / "wayang-api-core/src/main/java/tech/kayys/wayang/api/error/WemErrorCatalog.java"
DART = ROOT / "UI/studio/lib/features/api/generated/wem_error_catalog.g.dart"


def load_registry():
    sys.path.insert(0, str(ROOT / "tools/wem"))
    import validate_registry
    validate_registry.validate()
    return json.loads(REGISTRY.read_text(encoding="utf-8"))


def quoted(value):
    return json.dumps(value, ensure_ascii=True)


def render_java(registry):
    codes = sorted(registry["codes"].items())
    constants = "\\n".join(
        f"    public static final String {code.replace('-', '_')} = {quoted(code)};"
        for code, _ in codes
    )
    rows = ",\\n".join(
        "            Map.entry(" + quoted(code) + ", new Definition("
        + quoted(code) + f", WemErrorCategory.{item['category']}, "
        + f"WemErrorSeverity.{item['defaultSeverity']}, {str(item['defaultRetryable']).lower()}, "
        + f"{item['defaultHttpStatus']}, {quoted(item['messageKey'])}, "
        + f"{quoted(item['status'])}, {quoted(item['owner'])}))"
        for code, item in codes
    )
    return """// GENERATED FILE. DO NOT EDIT; run python3 tools/wem/generate_catalogs.py.
package tech.kayys.wayang.api.error;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Registry-backed, immutable definitions generated from contracts/errors/registry.json. */
public final class WemErrorCatalog {
    """ + constants + """

    private static final Map<String, Definition> DEFINITIONS = Map.ofEntries(
""" + rows + """
    );

    private WemErrorCatalog() {
    }

    public static Optional<Definition> find(String code) {
        return Optional.ofNullable(DEFINITIONS.get(Objects.requireNonNull(code, "code")));
    }

    public static Definition require(String code) {
        return find(code).orElseThrow(() -> new IllegalArgumentException("Unregistered WEM error code: " + code));
    }

    public static Map<String, Definition> definitions() {
        return DEFINITIONS;
    }

    public record Definition(
            String code,
            WemErrorCategory category,
            WemErrorSeverity severity,
            boolean retryable,
            int defaultHttpStatus,
            String messageKey,
            String status,
            String owner) {
    }
}
"""


def render_dart(registry):
    rows = []
    for code, item in sorted(registry["codes"].items()):
        rows.append(
            f"    {quoted(code)}: WemErrorDefinition(\n"
            f"      code: {quoted(code)},\n"
            f"      category: {quoted(item['category'])},\n"
            f"      severity: {quoted(item['defaultSeverity'])},\n"
            f"      retryable: {str(item['defaultRetryable']).lower()},\n"
            f"      defaultHttpStatus: {item['defaultHttpStatus']},\n"
            f"      messageKey: {quoted(item['messageKey'])},\n"
            f"      status: {quoted(item['status'])},\n"
            f"      owner: {quoted(item['owner'])},\n"
            "    ),"
        )
    return """// GENERATED FILE. DO NOT EDIT; run python3 tools/wem/generate_catalogs.py.
/// Registry-backed WEM definitions generated from contracts/errors/registry.json.

class WemErrorDefinition {
  const WemErrorDefinition({
    required this.code,
    required this.category,
    required this.severity,
    required this.retryable,
    required this.defaultHttpStatus,
    required this.messageKey,
    required this.status,
    required this.owner,
  });

  final String code;
  final String category;
  final String severity;
  final bool retryable;
  final int defaultHttpStatus;
  final String messageKey;
  final String status;
  final String owner;
}

abstract final class WemErrorCatalog {
  static const Map<String, WemErrorDefinition> definitions = {
""" + "\\n".join(rows) + """
  };

  static WemErrorDefinition? find(String code) => definitions[code];
}
"""


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--check", action="store_true", help="fail if generated files are stale; do not write")
    args = parser.parse_args()
    registry = load_registry()
    outputs = ((JAVA, render_java(registry)), (DART, render_dart(registry)))
    stale = []
    for path, expected in outputs:
        if args.check:
            if not path.is_file() or path.read_text(encoding="utf-8") != expected:
                stale.append(path.relative_to(ROOT).as_posix())
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(expected, encoding="utf-8", newline="\\n")
            print(f"Generated {path.relative_to(ROOT)}")
    if stale:
        print("Generated WEM catalogs are stale: " + ", ".join(stale), file=sys.stderr)
        return 1
    if args.check:
        print("WEM generated catalogs are up to date.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
