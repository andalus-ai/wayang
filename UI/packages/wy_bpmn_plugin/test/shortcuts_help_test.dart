import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/shortcuts_help.dart';

void main() {
  test('every shortcut group has non-empty keys and descriptions', () {
    expect(bpmnShortcutHelp, isNotEmpty);
    for (final group in bpmnShortcutHelp.entries) {
      expect(group.value, isNotEmpty, reason: group.key);
      for (final shortcut in group.value) {
        expect(shortcut.keys.trim(), isNotEmpty);
        expect(shortcut.does.trim(), isNotEmpty);
      }
    }
  });

  test('the sheet mentions the keyboard bindings registered by the canvas', () {
    final canvas = File('lib/bpmn_canvas.dart').readAsStringSync();
    final sheet = bpmnShortcutHelp.values
      .expand((group) => group)
      .map((shortcut) => '${shortcut.keys} ${shortcut.does}')
      .join('\n')
      .toLowerCase();
    const bindings = <String, String>{
      'LogicalKeyboardKey.delete': 'delete',
      'LogicalKeyboardKey.escape': 'esc',
      'LogicalKeyboardKey.keyA': 'ctrl/cmd + a',
      'LogicalKeyboardKey.keyC': 'copy',
      'LogicalKeyboardKey.keyF,': 'find',
      'LogicalKeyboardKey.keyZ': 'undo',
      'LogicalKeyboardKey.keyY': 'redo',
      'LogicalKeyboardKey.arrowLeft': 'arrow',
      'LogicalKeyboardKey.f1': 'f1',
    };
    for (final entry in bindings.entries) {
      if (canvas.contains(entry.key)) {
        expect(sheet, contains(entry.value), reason: '${entry.key} is bound but absent from the sheet');
      }
    }
  });
}
