import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wds/wds.dart';

void main() {
  test('public barrel exposes shared tokens and semantic roles', () {
    expect(WdsSpacing.md, 12);
    expect(WdsRadius.md, 12);
    expect(WdsSemanticColors.light.textPrimary, isNotNull);
  });

  testWidgets('public barrel exposes renderable shared components', (
    tester,
  ) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: Center(
            child: WdsBadge(label: 'Ready', tone: WdsBadgeTone.success),
          ),
        ),
      ),
    );

    expect(find.text('Ready'), findsOneWidget);
  });
}
