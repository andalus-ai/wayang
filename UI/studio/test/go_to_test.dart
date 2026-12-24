import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/shell/go_to.dart';

void main() {
  testWidgets('Ctrl+K opens Go to from the shell focus scope', (tester) async {
    var opened = 0;
    await tester.pumpWidget(
      MaterialApp(
        home: withGoToShortcuts(
          onOpen: () => opened++,
          child: const Focus(
            autofocus: true,
            child: Scaffold(body: Text('Studio')),
          ),
        ),
      ),
    );

    await tester.sendKeyDownEvent(LogicalKeyboardKey.controlLeft);
    await tester.sendKeyEvent(LogicalKeyboardKey.keyK);
    await tester.sendKeyUpEvent(LogicalKeyboardKey.controlLeft);

    expect(opened, 1);
  });

  testWidgets('Cmd+K opens Go to from the shell focus scope', (tester) async {
    var opened = 0;
    await tester.pumpWidget(
      MaterialApp(
        home: withGoToShortcuts(
          onOpen: () => opened++,
          child: const Focus(
            autofocus: true,
            child: Scaffold(body: Text('Studio')),
          ),
        ),
      ),
    );

    await tester.sendKeyDownEvent(LogicalKeyboardKey.metaLeft);
    await tester.sendKeyEvent(LogicalKeyboardKey.keyK);
    await tester.sendKeyUpEvent(LogicalKeyboardKey.metaLeft);

    expect(opened, 1);
  });

  testWidgets('Ctrl+K does not steal focus from a text field', (tester) async {
    var opened = 0;
    await tester.pumpWidget(MaterialApp(
      home: withGoToShortcuts(
        onOpen: () => opened++,
        child: const Scaffold(body: TextField(autofocus: true)),
      ),
    ));
    await tester.pump();
    await tester.sendKeyDownEvent(LogicalKeyboardKey.controlLeft);
    await tester.sendKeyEvent(LogicalKeyboardKey.keyK);
    await tester.sendKeyUpEvent(LogicalKeyboardKey.controlLeft);
    expect(opened, 0);
  });

  testWidgets('Cmd+K does not steal focus from a text field', (tester) async {
    var opened = 0;
    await tester.pumpWidget(MaterialApp(
      home: withGoToShortcuts(
        onOpen: () => opened++,
        child: const Scaffold(body: TextField(autofocus: true)),
      ),
    ));
    await tester.pump();
    await tester.sendKeyDownEvent(LogicalKeyboardKey.metaLeft);
    await tester.sendKeyEvent(LogicalKeyboardKey.keyK);
    await tester.sendKeyUpEvent(LogicalKeyboardKey.metaLeft);
    expect(opened, 0);
  });

  const all = [
    GoToEntry('dashboard', 'Overview', Icons.home, group: 'Workspace'),
    GoToEntry('bpmn', 'Process Designer', Icons.account_tree, group: 'Build'),
    GoToEntry('dmn', 'Decision Tables', Icons.table_chart, group: 'Build'),
    GoToEntry('runs', 'Runs', Icons.play_arrow, group: 'Operate'),
    GoToEntry('secrets', 'Secrets', Icons.key, group: 'Connect'),
  ];

  test('an empty query keeps every section in order', () {
    expect(filterGoTo(all, '  ').map((e) => e.key),
        ['dashboard', 'bpmn', 'dmn', 'runs', 'secrets']);
  });

  test('matches every word in labels, ignoring case, and ranks prefixes first',
      () {
    expect(filterGoTo(all, 'design').map((e) => e.key), ['bpmn']);
    expect(filterGoTo(all, 'PROCESS des').map((e) => e.key), ['bpmn']);
    expect(filterGoTo(all, 'r').map((e) => e.key).first, 'runs');
    expect(filterGoTo(all, 'zzz'), isEmpty);
  });

  test('matches navigation groups without changing destination identity', () {
    expect(filterGoTo(all, 'build').map((e) => e.key), ['bpmn', 'dmn']);
    expect(filterGoTo(all, 'workspace overview').map((e) => e.key),
        ['dashboard']);
  });

  test('keeps source order among matches with equal ranking', () {
    expect(filterGoTo(all, 'build').map((e) => e.label),
        ['Process Designer', 'Decision Tables']);
  });
}
