# DMN Excel import and export

The DMN plugin provides XLSX rule-grid interchange through
`dmn/dmn_excel.dart` (also exported from `wy_dmn_plugin.dart`).

## Workbook shape

- The first non-empty worksheet is used.
- The first row contains decision-table column labels.
- Input columns, output columns, and an optional `Note` column are matched by
  trimmed, case-insensitive labels; order is independent of the DMN table.
- Unknown columns are returned in `ignoredColumns`.
- Missing input columns default to `-`; missing output columns default to an
  empty expression.
- Blank data rows are skipped and import is capped at 500 rules, 100 columns,
  and 5 MiB.

## Safe workflow

Call `rulesFromExcel(bytes, table, newId)` to obtain a previewable
`DmnExcelImport`. The codec does not mutate the table or persist anything.
The host UI should display the worksheet name, imported row count, ignored
columns, and parse errors. The preview may allow users to correct input tests,
output expressions, and notes before import. Any edit invalidates the previous
validation result and recomputes duplicate analysis; the host must validate the exact
edited candidate against the current decision table again before enabling
confirmation. The preview must keep all workbook rows visible, surface row and
table-level findings, and block append while validation is stale or contains
errors.

Call `rulesToExcel(table)` to produce XLSX bytes. Cells are emitted as explicit
text values so FEEL expressions and formula-looking strings are preserved as
data rather than evaluated as spreadsheet formulas.

## File exchange boundary

The plugin owns `DmnFileExchangePort` and its provider. The host implements
`pickXlsx` and `saveXlsx` using its platform's picker/download facilities.
A selected `DmnXlsxFile` contains copied bytes rather than a platform file
handle, so parsing stays deterministic and testable in the plugin.

Use `dmnXlsxFileName(table.name)` when suggesting an export filename. The
helper strips path/control characters and supplies a fallback for blank names.
Cancellation is represented by a null picker result and should not be shown as
an error. File operations remain separate from editor mutation and repository
persistence.

The host should preview and validate imported rules before calling the
controller's `appendRules`, which records the entire import as one undo step.
Workbook edits remain isolated in the preview until confirmation. Before
appending, the host must also verify that the editor still holds the same table
instance used to build and validate the candidate; if the table changed while
the preview was open, discard the selection and ask the user to retry.
