#!/usr/bin/env python3
"""Repository-wide WDS legacy identifier census for Studio Dart sources.

Run from the repository root:
  python3 studio/tool/wds_legacy_census.py
  python3 studio/tool/wds_legacy_census.py --json
"""
from __future__ import annotations

import argparse
import json
import re
from collections import Counter, defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCAN_ROOTS = (ROOT / "studio/lib", ROOT / "studio/test")
LEGACY = (
    "SurfacePanel", "StatusPill", "ScreenHeader", "KpiCard", "EmptyState",
    "LoadingView", "ErrorView", "AppSearchField", "KeyValueRow",
    "PanelSectionLabel", "showConfirmDialog", "showToast",
    "confirmDiscardEdits", "AppRadius",
)
PATTERN = re.compile(r"\\b(" + "|".join(map(re.escape, LEGACY)) + r")\\b")
GENERATED_SUFFIXES = (".g.dart", ".freezed.dart", ".mocks.dart")


def classify(line: str, symbol: str, in_block_comment: bool) -> str:
    stripped = line.strip()
    if in_block_comment or stripped.startswith(("//", "/*", "*", "*/")):
        return "comment"
    if re.match(r"^(import|export|part)\\s", stripped):
        return "import-or-directive"
    if re.match(r"^(abstract\\s+)?(class|mixin|enum|extension|typedef)\\s+" + re.escape(symbol) + r"\\b", stripped):
        return "declaration"
    if re.match(r"^(?:const|final|var|late|static)\\s+" + re.escape(symbol) + r"\\b", stripped):
        return "declaration"
    if re.search(r"\\b" + re.escape(symbol) + r"\\s*\\(", line):
        return "constructor-or-function-call"
    if re.search(r"\\b" + re.escape(symbol) + r"\\s*\\.", line):
        return "qualified-reference"
    return "other-reference"


def scan_file(path: Path):
    try:
        source = path.read_text(encoding="utf-8")
    except (OSError, UnicodeError) as error:
        return [], str(error)
    found = []
    in_block_comment = False
    for number, line in enumerate(source.splitlines(), 1):
        for match in PATTERN.finditer(line):
            symbol = match.group(1)
            found.append({
                "file": path.relative_to(ROOT).as_posix(),
                "line": number,
                "symbol": symbol,
                "kind": classify(line, symbol, in_block_comment),
                "source": line.strip(),
            })
        # Track block comments for subsequent lines; inline comment starts are
        # classified on the current line and do not affect earlier matches.
        opens = line.count("/*")
        closes = line.count("*/")
        if opens > closes:
            in_block_comment = True
        elif closes:
            in_block_comment = False
    return found, None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--json", action="store_true", help="emit machine-readable JSON")
    args = parser.parse_args()

    files = []
    occurrences = []
    errors = []
    for root in SCAN_ROOTS:
        if not root.exists():
            errors.append(f"Missing scan root: {root.relative_to(ROOT)}")
            continue
        for path in sorted(root.rglob("*.dart")):
            if any(part in {"build", ".dart_tool", "generated"} for part in path.parts):
                continue
            if path.name.endswith(GENERATED_SUFFIXES):
                continue
            files.append(path)
            found, error = scan_file(path)
            occurrences.extend(found)
            if error:
                errors.append(f"{path.relative_to(ROOT)}: {error}")

    by_symbol = Counter(item["symbol"] for item in occurrences)
    by_kind = Counter(item["kind"] for item in occurrences)
    by_root = defaultdict(Counter)
    for item in occurrences:
        root = "test" if item["file"].startswith("studio/test/") else "lib"
        by_root[root][item["kind"]] += 1

    report = {
        "scan_roots": [p.relative_to(ROOT).as_posix() for p in SCAN_ROOTS],
        "dart_files_scanned": len(files),
        "legacy_symbols": list(LEGACY),
        "total_occurrences": len(occurrences),
        "by_symbol": dict(sorted(by_symbol.items())),
        "by_kind": dict(sorted(by_kind.items())),
        "by_root_and_kind": {k: dict(sorted(v.items())) for k, v in sorted(by_root.items())},
        "occurrences": occurrences,
        "errors": errors,
        "limitations": [
            "Textual identifier scan; review ambiguous references and string literals manually.",
            "Plugin-contributed screens from separately installed packages are outside these roots.",
            "A match is not automatically a rendered widget call site; use the kind and source fields.",
        ],
    }
    if args.json:
        print(json.dumps(report, indent=2))
        return

    print("Wayang Studio WDS legacy identifier census")
    print(f"Dart files scanned: {report['dart_files_scanned']}")
    print(f"Legacy identifier occurrences: {report['total_occurrences']}")
    print("\\nBy identifier:")
    for symbol in LEGACY:
        print(f"  {symbol}: {by_symbol[symbol]}")
    print("\\nBy occurrence kind:")
    for kind, count in sorted(by_kind.items()):
        print(f"  {kind}: {count}")
    print("\\nOccurrences (path:line [kind] symbol):")
    for item in occurrences:
        print(f"  {item['file']}:{item['line']} [{item['kind']}] {item['symbol']}")
    if errors:
        print("\\nScan errors:")
        for error in errors:
            print(f"  {error}")


if __name__ == "__main__":
    main()
