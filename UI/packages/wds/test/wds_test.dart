import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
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
  testWidgets('error view works without a settings action', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: ErrorView(
            message: 'The process catalog could not be loaded.',
            needsSettings: true,
            onRetry: () {},
          ),
        ),
      ),
    );

    expect(find.text('Something went wrong'), findsOneWidget);
    expect(
      find.text('The process catalog could not be loaded.'),
      findsOneWidget,
    );
    expect(find.text('Retry'), findsOneWidget);
    expect(find.text('Open Settings'), findsNothing);
  });

  testWidgets('error view only offers settings when a callback is supplied', (
    tester,
  ) async {
    var openedSettings = false;
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: ErrorView(
            message: 'Sign in is required.',
            needsSettings: true,
            onPressed: () => openedSettings = true,
          ),
        ),
      ),
    );

    expect(find.text('Cannot connect'), findsOneWidget);
    expect(find.text('Open Settings'), findsOneWidget);
    await tester.tap(find.text('Open Settings'));
    expect(openedSettings, isTrue);
  });
}
