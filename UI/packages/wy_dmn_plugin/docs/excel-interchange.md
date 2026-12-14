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
columns, and parse errors; then validate the proposed rules and ask for
confirmation before appending them as one editor undo step.

Call `rulesToExcel(table)` to produce XLSX bytes. Cells are emitted as explicit
text values so FEEL expressions and formula-looking strings are preserved as
data rather than evaluated as spreadsheet formulas.

The codec is deliberately separate from Studio file picking, downloads,
repository persistence, and editor state. Hosts own those integration details.
