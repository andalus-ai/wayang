import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/shell/go_to.dart';

void main() {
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
