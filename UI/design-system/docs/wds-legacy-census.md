# WDS legacy source census

**Purpose:** make the remaining legacy-widget inventory repeatable across all
platform-owned Studio Dart source and test files.

## Run

From the repository root:

```bash
python3 studio/tool/wds_legacy_census.py
```

For machine-readable output suitable for CI artifacts or later trend reports:

```bash
python3 studio/tool/wds_legacy_census.py --json > wds-legacy-census.json
```

The Studio CI job also generates `studio/build/wds-census/legacy-census.json`
and uploads it as the `wds-legacy-census` workflow artifact (14-day retention).
The job prints file and occurrence totals in its log. The artifact is a raw
identifier census; it is not a reviewed count of rendered legacy widgets.

The scanner walks `studio/lib/` and `studio/test/`, skips Dart-generated
files (`.g.dart`, `.freezed.dart`, `.mocks.dart`) and generated/build
directories, and reports file/line/symbol evidence. The tracked legacy
identifiers include the compatibility widgets, app-level composition helpers
and `AppRadius` token alias.

## How to interpret the output

Occurrences are grouped into these textual categories:

- `declaration`: a declaration line for the named API.
- `import-or-directive`: an import/export/part line.
- `comment`: a comment line (including lines inside a block comment).
- `constructor-or-function-call`: a symbol followed by an opening parenthesis.
- `qualified-reference`: a symbol followed by a dot, such as a token alias.
- `other-reference`: any remaining identifier occurrence requiring review.

The report deliberately preserves every file/line occurrence. Do not treat the
sum of all categories as the number of rendered legacy widgets. For production
migration planning, review `studio/lib/` occurrences and distinguish actual
call sites from declarations, imports, comments, type references and string
literals. Test-only references should be tracked separately.

## Review checklist

1. Run the scanner on the current checkout and retain the JSON output with the
   commit SHA and date.
2. Review every production occurrence and assign its screen/feature owner.
3. Verify whether each occurrence is a real rendered call site, a compatibility
   adapter declaration, a token alias, a comment, or a non-rendering reference.
4. Migrate only verified generic presentation call sites to WDS. Keep
   application-level loading/error, confirmation, toast, navigation and editor
   lifecycle helpers host-owned unless their behavior is first separated.
5. Re-run after each migration and compare the reviewed production call-site
   inventory, not just raw token totals.
6. Keep compatibility facades until the repository and supported downstream
   consumers have no remaining dependency.

## Scope and limitations

This is a local source scanner, not a runtime plugin inventory. Separately
installed plugin packages and destinations discovered from plugin metadata are
outside `studio/lib/` and `studio/test/`; audit those from the host's
installed-plugin registry. The scanner is textual and intentionally does not
claim to parse Dart syntax or resolve imports. It may report matches inside
string literals and ambiguous type references; human review is required.

The GitHub connector environment used for this milestone could inspect the
repository tree and selected files but could not execute a complete local
`rg`/Python scan against a checkout. Therefore this change adds the
reproducible scanner and evidence format; it does **not** publish fabricated
repository-wide totals. Run it in CI or a local checkout before declaring the
global call-site census complete.


## CI integration

The Studio job runs the scanner after `flutter analyze` and `flutter test`. The
report is uploaded even when a preceding Studio step fails, when a report file
exists. A scanner read error fails the census step so an incomplete report is
not silently accepted. The artifact can be downloaded from the corresponding
GitHub Actions run and retained alongside the exact commit SHA.
