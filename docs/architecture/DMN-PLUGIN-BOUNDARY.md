# DMN Plugin Repository Boundary

## Status

The plugin-owned repository port and the Studio adapter are introduced as the
first migration slice. The package-owned editor controller now depends on `DmnRepositoryPort`;
the active screen still imports the legacy WDS provider and has not yet been
migrated. This is a partial boundary, not a claim that the full DMN plugin is
independently hostable.

## Ownership

- `wy_dmn_plugin` owns DMN decision-table models, editor behavior, and the
  narrow `DmnRepositoryPort` contract.
- Studio owns `WayangRepository`, its API client, definition-kind mapping,
  and the concrete `StudioDmnRepositoryAdapter`.
- The host supplies the port through
  `dmnRepositoryPortProvider` at the Studio composition root.
- The plugin contract exposes decision-table operations only. It does not
  expose Studio's generic repository, API transport, or definition-kind enum.

## Contract operations

| Operation | Contract result |
|---|---|
| Load draft/latest table | `DmnDecisionTable` |
| Save draft | Saved `DmnDecisionTable` |
| Validate | `ValidationReport` |
| Publish | Immutable published version number |

Host transport errors are translated to `DmnRepositoryException`; the plugin
must not need to know the host's `WayangApiException`.

## Remaining migration

1. Move list-level table actions behind a separate, narrow catalog/actions
   contract rather than expanding the editor port.
2. Replace the DMN screen's remaining legacy imports with public package APIs.
3. Add adapter and composition tests; only then claim the DMN plugin is
   independently hostable.

This staged approach keeps the editor persistence contract small and avoids
turning the repository port into a generic Studio service locator.

## Catalog boundary

The DMN table picker has a separate `DmnCatalogPort` contract for listing
decision-table summaries and deleting mutable drafts. Its host-neutral
`DmnTableSummary` does not expose Studio's generic `DefinitionSummary` or
`DefinitionKind`. Studio adapts its definition catalog in
`StudioDmnCatalogAdapter` and registers it at the host composition root.
The editor's `DmnRepositoryPort` remains focused on one table's load, save,
validate, and publish lifecycle.

The legacy screen has not yet been switched to these package providers; that
integration remains a separate migration step.


## Screen decomposition

The legacy DMN screen has been decomposed into focused library parts:

- `screens/dmn_screen.dart` owns the page shell, table selection, and top-level actions.
- `screens/dmn_screen/editor.dart` owns the editor layout and responsive composition.
- `screens/dmn_screen/decision_grid.dart` owns the decision grid and its cell/header widgets.
- `screens/dmn_screen/test_panel.dart` owns the table evaluation panel.

This is a structural extraction only. The screen still imports the legacy WDS DMN models,
providers, and UI helpers; it does not yet consume the new plugin-owned catalog and
repository providers. The extraction intentionally preserves private widget visibility
within one Dart library and avoids widening the public package API prematurely.


## Evaluation boundary

The server-side decision test panel calls `DmnEvaluationPort` through
`dmnEvaluationPortProvider`. The plugin owns the contract and stable
`DmnEvaluationException`; Studio owns `StudioDmnEvaluationAdapter`, which
maps the operation to `WayangRepository.testTable` and translates transport
errors. Evaluation remains separate from catalog and persistence contracts,
so the DMN package does not need to know the Studio repository or HTTP error
class.


## Excel file-transfer boundary

The plugin owns XLSX serialization, parsing, and import validation. It does
not own platform file APIs. DmnExcelFilePort provides two host capabilities:
select one workbook (with cancellation represented by null) and save
workbook bytes with a suggested filename. The host registers the implementation
through dmnExcelFilePortProvider. This keeps browser, desktop, and mobile
file handling outside the DMN package and makes import/export behavior
testable with a fake port.


## Studio Excel file adapter

Studio implements `DmnExcelFilePort` with the cross-platform `file_picker`
package. The adapter restricts selection to XLSX, enforces the plugin's 5 MiB
input limit before and after reading, copies returned byte buffers, and
normalizes save names. Browser downloads and native save dialogs remain
host-owned. The plugin itself has no platform file-picker dependency.


## DMN Excel editor workflow

The decision-grid Excel menu delegates file selection and saving to the
host-provided `DmnExcelFilePort`. The plugin parses workbook bytes with its
own codec and presents a read-only preview before applying any changes.
The preview reports the selected worksheet, imported rule count, ignored
columns, parse errors, and a bounded sample of rows. A failed or cancelled
import does not mutate the editor. Confirming a valid preview appends the
entire imported batch through `DmnController.appendRules`, which records one
undo step. Export serializes the current editor buffer and asks the host to
save the generated XLSX bytes.


## Excel worksheet inspection and column mapping

The DMN-owned Excel codec exposes a read-only workbook inspection result with
non-empty worksheet names, header labels, and data-row counts. Import callers
may select a worksheet explicitly; when no worksheet is supplied, the existing
first-non-empty-sheet behavior is preserved.

The import options also support explicit source-column indexes keyed by stable
DMN column IDs, plus an optional note-column index. This supports renamed and
reordered spreadsheet headers without coupling the codec to Flutter widgets or
Studio file APIs. Empty mappings retain case-insensitive automatic header
matching. Duplicate matching headers are rejected rather than silently taking
the first occurrence, and explicit mappings reject out-of-range or reused
source columns before any rules are created.

The codec remains responsible only for inspection, parsing, and mapping.
A future UI slice can consume the inspection model to render worksheet and
column selectors while preserving the existing preview, validation, and
single-undo-step apply flow.


## Excel import mapping experience

The DMN plugin's import flow inspects the selected workbook before parsing rules.
The mapping dialog is a separate UI module: it lets users choose a worksheet
and map spreadsheet columns to stable DMN input/output column IDs, with an
optional annotation column. Unique matching headers are preselected, while
ambiguous or renamed headers can be mapped explicitly. A source column can be
left unmapped; the codec then applies the normal DMN input/output defaults.

The dialog returns `DmnExcelImportOptions` and does not mutate the decision
table. The editor passes those options to the plugin-owned codec, validates the
candidate table, and shows the existing import preview before appending rules
as one undoable operation. Studio continues to own only platform file picking
and saving through the file-transfer port.


## Excel duplicate-aware import policy

Before applying an Excel import, the editor compares each imported row with
existing rules and earlier rows in the workbook. Duplicate identity is the
ordered input/output expression tuple after trimming surrounding whitespace;
rule IDs and annotations are not part of the comparison. Every imported
occurrence is compared against the existing table and the first workbook
occurrence, so a row can be reported as both an existing-table match and a
repeat of an earlier workbook row. The first workbook occurrence is retained
as the reference row even when it also matches an existing rule.

The default import policy skips duplicate rows and reports the skipped count.
Users may explicitly opt to include all duplicate rows. Import never replaces
or edits existing rules. Accepted rows are still appended as one undoable
editor operation, and cancelling the preview leaves the table unchanged.


## Excel duplicate status in the row preview

The import preview now includes an import-status column for each visible
workbook row. Non-duplicates are marked for append. Duplicate rows show whether
they will be skipped or included under the current checkbox choice, together
with concise reasons (existing-table match and/or an earlier workbook row).
The tooltip retains the full explanation, including existing rule IDs and
the exact earlier workbook row numbers. Changing the include-duplicates option
updates the row statuses and append count together; the preview remains
read-only until the user confirms the batch.


## Excel import row-level validation feedback

The import preview associates validation findings with workbook rows through
the validator's `elementId` when it matches an imported rule ID. Each row
shows its validation error or warning count alongside its duplicate decision;
the tooltip contains the full messages and duplicate explanation. Findings
without a matching imported rule ID remain table-level findings in the
validation summary. Validation errors continue to block the whole append
operation; row-level feedback is diagnostic and does not silently discard
invalid rows.
