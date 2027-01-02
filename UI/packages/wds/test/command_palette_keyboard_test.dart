import 'dart:ui';

import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wds/wds.dart';

void main() {
  const items = [
    WdsCommandItem(id: 'first', label: 'First', icon: Icons.home),
    WdsCommandItem(
      id: 'disabled',
      label: 'Disabled',
      icon: Icons.block,
      enabled: false,
    ),
    WdsCommandItem(id: 'second', label: 'Second', icon: Icons.settings),
  ];

  Future<void> pumpPalette(
    WidgetTester tester, {
    required ValueChanged<WdsCommandItem> onSelected,
    VoidCallback? onDismiss,
  }) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: WdsCommandPalette(
            items: items,
            onSelected: onSelected,
            onDismiss: onDismiss,
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
  }

  testWidgets('ArrowDown and ArrowUp move selection and skip disabled items', (
    tester,
  ) async {
    await pumpPalette(tester, onSelected: (_) {});

    ListTile tile(String label) => tester.widget<ListTile>(
      find.ancestor(of: find.text(label), matching: find.byType(ListTile)),
    );

    expect(tile('First').selected, isTrue);
    expect(tile('Disabled').selected, isFalse);

    await tester.sendKeyEvent(LogicalKeyboardKey.arrowDown);
    await tester.pump();
    expect(tile('Second').selected, isTrue);

    await tester.sendKeyEvent(LogicalKeyboardKey.arrowUp);
    await tester.pump();
    expect(tile('First').selected, isTrue);
  });

  testWidgets('Enter selects the highlighted enabled result', (tester) async {
    WdsCommandItem? selected;
    await pumpPalette(tester, onSelected: (item) => selected = item);

    await tester.sendKeyEvent(LogicalKeyboardKey.arrowDown);
    await tester.sendKeyEvent(LogicalKeyboardKey.enter);

    expect(selected?.id, 'second');
  });

  testWidgets('Escape invokes the optional dismiss callback', (tester) async {
    var dismissed = false;
    await pumpPalette(
      tester,
      onSelected: (_) {},
      onDismiss: () => dismissed = true,
    );

    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    expect(dismissed, isTrue);
  });

  testWidgets('selection is exposed through selected semantics', (
    tester,
  ) async {
    await pumpPalette(tester, onSelected: (_) {});

    final semantics = tester.getSemantics(
      find
          .ancestor(of: find.text('First'), matching: find.byType(Semantics))
          .first,
    );
    expect(semantics.hasFlag(SemanticsFlag.isSelected), isTrue);
  });
  testWidgets('modal dismissal restores focus to its invoking control', (
    tester,
  ) async {
    final triggerFocusNode = FocusNode();
    addTearDown(triggerFocusNode.dispose);

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: TextButton(
            focusNode: triggerFocusNode,
            onPressed: () => showWdsCommandPalette<void>(
              context: tester.element(find.byType(TextButton)),
              items: items,
              onSelected: (_) {},
            ),
            child: const Text('Open palette'),
          ),
        ),
      ),
    );

    await tester.tap(find.text('Open palette'));
    await tester.pumpAndSettle();
    expect(find.byType(WdsCommandPalette), findsOneWidget);

    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await tester.pumpAndSettle();

    expect(find.byType(WdsCommandPalette), findsNothing);
    expect(triggerFocusNode.hasFocus, isTrue);
  });
}
