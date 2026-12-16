import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn/dmn_excel.dart';
import 'package:wy_dmn_plugin/dmn_controller.dart';

import 'support/fake_dmn_repository.dart';

void main() {
  test('confirmed workbook import appends the batch as one undoable edit', () {
    const table = DmnDecisionTable(
      id: 'decision',
      inputs: [DmnColumn(id: 'age', label: 'Age')],
      outputs: [DmnColumn(id: 'tier', label: 'Tier')],
      rules: [
        DmnRule(
          id: 'existing',
          inputEntries: ['-'],
          outputEntries: ['"unknown"'],
        ),
      ],
    );
    final controller = DmnController(FakeDmnRepository(), '');
    controller.seed(table);

    final workbook = rulesToExcel(table.copyWith(
      rules: const [
        DmnRule(
          id: 'source-a',
          inputEntries: ['< 18'],
          outputEntries: ['"minor"'],
        ),
        DmnRule(
          id: 'source-b',
          inputEntries: ['>= 18'],
          outputEntries: ['"adult"'],
        ),
      ],
    ));
    final imported = rulesFromExcel(
      Uint8List.fromList(workbook),
      controller.state.table!,
      controller.newRuleId,
    );

    expect(imported.error, isNull);
    expect(imported.rules, hasLength(2));

    // Mirrors the editor's confirmation action; parsing alone is read-only.
    expect(controller.state.table!.rules, hasLength(1));
    controller.appendRules(imported.rules);
    expect(controller.state.table!.rules, hasLength(3));
    expect(controller.state.canUndo, isTrue);

    controller.undo();
    expect(controller.state.table!.rules.map((rule) => rule.id), ['existing']);
  });
}
