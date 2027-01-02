import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_core/wy_core.dart';

void main() {
  test('public barrel exposes theme foundations and utilities', () {
    expect(WdsSpacing.lg, 16);
    expect(AppTheme.light(useGoogleFonts: false).brightness, Brightness.light);
    expect(asMap({'answer': 42})['answer'], 42);
    expect(asMap(null), isEmpty);
  });

  test('browser preference helpers are safe in test environments', () {
    expect(readPreference('mode'), isNull);
    expect(() => writePreference('mode', 'agent'), returnsNormally);
  });
}
