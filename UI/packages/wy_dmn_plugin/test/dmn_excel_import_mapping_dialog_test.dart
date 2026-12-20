import 'dart:typed_data';

import 'package:excel/excel.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn/dmn_excel.dart';
import 'package:wy_dmn_plugin/screens/dmn_excel_import_mapping_dialog.dart';

DmnDecisionTable _table() => const DmnDecisionTable(
      id: 'decision',
      name: 'Risk',
      inputs: [
        DmnColumn(id: 'age', label: 'Age'),
      ],
      outputs: [
        DmnColumn(id: 'tier', label: 'Tier'),
      ],
    );

Uint8List _workbook() {
  final workbook = Excel.createExcel();
  workbook['Overview'].appendRow([TextCellValue('Read me')]);
  workbook['Rules'].appendRow([
    TextCellValue('Age'),
    TextCellValue('Tier'),
    TextCellValue('Note'),
  ]);
  workbook['Rules'].appendRow([
    TextCellValue('>= 18'),
    TextCellValue('"adult"'),
    TextCellValue('adult applicants'),
  ]);
  return Uint8List.fromList(workbook.encode()!);
}

void main() {
  testWidgets('selects worksheet and returns its automatic column mapping',
      (tester) async {
    final inspection = inspectExcelWorkbook(_workbook());
    expect(inspection.error, isNull);

    DmnExcelImportOptions? selected;
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: Builder(
            builder: (context) => TextButton(
              onPressed: () async {
                selected = await showDmnExcelImportMappingDialog(
                  context,
                  table: _table(),
                  inspection: inspection,
                );
              },
              child: const Text('Open mapping'),
            ),
          ),
        ),
      ),
    );

    await tester.tap(find.text('Open mapping'));
    await tester.pumpAndSettle();

    await tester.tap(find.byKey(const ValueKey('dmn-excel-worksheet')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Rules · 1 rows').last);
    await tester.pumpAndSettle();

    await tester.tap(find.text('Preview import'));
    await tester.pumpAndSettle();

    expect(selected, isNotNull);
    expect(selected!.worksheetName, 'Rules');
    expect(selected!.columnIndexesById, {'age': 0, 'tier': 1});
    expect(selected!.noteColumnIndex, 2);
    expect(selected!.useExplicitColumnMapping, isTrue);
  });

  testWidgets('allows a source column to be left unmapped', (tester) async {
    final inspection = inspectExcelWorkbook(_workbook());
    DmnExcelImportOptions? selected;
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: Builder(
            builder: (context) => TextButton(
              onPressed: () async {
                selected = await showDmnExcelImportMappingDialog(
                  context,
                  table: _table(),
                  inspection: inspection,
                );
              },
              child: const Text('Open mapping'),
            ),
          ),
        ),
      ),
    );

    await tester.tap(find.text('Open mapping'));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('dmn-excel-worksheet')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Rules · 1 rows').last);
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('dmn-excel-column-age')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Not mapped · use default').first);
    await tester.pumpAndSettle();
    await tester.tap(find.text('Preview import'));
    await tester.pumpAndSettle();

    expect(selected!.columnIndexesById, {'tier': 1});
  });
}
