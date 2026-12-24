import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn_controller.dart';
import 'package:wy_schema/wy_schema.dart';

import 'support/fake_dmn_repository.dart';

DmnDecisionTable _table() => const DmnDecisionTable(
      id: 't',
      name: 'Risk',
      inputs: [
        DmnColumn(
            id: 'in1', label: 'Age', expression: 'age', type: DmnType.number)
      ],
      outputs: [DmnColumn(id: 'out1', label: 'Tier', type: DmnType.string)],
      rules: [
        DmnRule(id: 'a', inputEntries: ['< 18'], outputEntries: ['"minor"']),
        DmnRule(id: 'b', inputEntries: ['>= 18'], outputEntries: ['"adult"']),
      ],
    );

(DmnController, void Function(Duration)) _controller() {
  var t = DateTime(2026, 1, 1);
  final c = DmnController(
      FakeDmnRepository(),
      '',
      now: () => t);
  c.seed(_table());
  return (c, (d) => t = t.add(d));
}

void main() {
  test(
      'each structural edit is one undo step; redo replays it; a new edit clears redo',
      () {
    final (c, _) = _controller();
    c.removeRule('a');
    expect(c.state.table!.rules.length, 1);
    expect(c.state.canUndo, isTrue);
    c.undo();
    expect(c.state.table!.rules.length, 2);
    expect(c.state.canRedo, isTrue);
    c.redo();
    expect(c.state.table!.rules.length, 1);
    c.undo();
    c.renameTable('Other');
    expect(c.state.canRedo, isFalse);
  });

  test(
      'typing in one cell within a second is a single step; a pause or another cell starts a new one',
      () {
    final (c, tick) = _controller();
    c.setInputEntry('a', 0, '< 1');
    tick(const Duration(milliseconds: 200));
    c.setInputEntry('a', 0, '< 19');
    tick(const Duration(milliseconds: 200));
    c.setInputEntry('a', 0, '< 190');
    c.undo();
    expect(c.state.table!.rules.first.inputEntries.first, '< 18',
        reason: 'the three keystrokes were one step');
    c.redo();
    tick(const Duration(seconds: 3));
    c.setInputEntry('a', 0, '< 5'); // after a pause: new step
    c.setInputEntry('b', 0, '>= 5'); // different cell: new step
    c.undo();
    expect(c.state.table!.rules.last.inputEntries.first, '>= 18');
    expect(c.state.table!.rules.first.inputEntries.first, '< 5');
  });

  test(
      'undo and redo bump the epoch so the fields rebuild, and mark the table unsaved',
      () {
    final (c, _) = _controller();
    final e0 = c.state.epoch;
    c.renameTable('X');
    expect(c.state.epoch, e0);
    c.undo();
    expect(c.state.epoch, e0 + 1);
    expect(c.state.dirty, isTrue);
    c.redo();
    expect(c.state.epoch, e0 + 2);
  });

  test('undo with nothing to undo does nothing', () {
    final (c, _) = _controller();
    c.undo();
    c.redo();
    expect(c.state.table!.rules.length, 2);
    expect(c.state.canUndo, isFalse);
  });

  test(
      'duplicate puts a copy right below with a new id; move swaps; the ends do not move',
      () {
    final (c, _) = _controller();
    c.duplicateRule('a');
    expect(c.state.table!.rules.map((r) => r.id).toList().length, 3);
    expect(c.state.table!.rules[1].id == 'a', isFalse);
    expect(c.state.table!.rules[1].inputEntries, ['< 18']);
    expect(c.state.table!.rules[2].id, 'b');
    c.moveRule('b', -1);
    expect(c.state.table!.rules[1].id, 'b');
    c.moveRule('a', -1); // already first
    expect(c.state.table!.rules.first.id, 'a');
    c.moveRule('nope', 1);
    c.undo();
    c.undo();
    expect(c.state.table!.rules.length, 2);
  });

  test('history is capped', () {
    final (c, tick) = _controller();
    for (var i = 0; i < 130; i++) {
      tick(const Duration(seconds: 2));
      c.renameTable('n$i');
    }
    var steps = 0;
    while (c.state.canUndo) {
      c.undo();
      steps++;
    }
    expect(steps, 100);
  });

  test('candidate validation does not mutate the editor buffer', () async {
    DmnDecisionTable? validated;
    final repository = FakeDmnRepository(
      onValidate: (table) async {
        validated = table;
        return const ValidationReport(valid: true, items: []);
      },
    );
    final controller = DmnController(repository, '');
    controller.seed(_table());
    final imported = DmnRule(
      id: 'imported',
      inputEntries: const ['>= 65'],
      outputEntries: const ['\"senior\"'],
    );

    final report = await controller.validateCandidate(
      controller.state.table!.copyWith(
        rules: [...controller.state.table!.rules, imported],
      ),
    );

    expect(report.valid, isTrue);
    expect(validated!.rules, hasLength(3));
    expect(controller.state.table!.rules, hasLength(2));
    expect(controller.state.dirty, isFalse);
  });

  test('appended rules are one undo step and get distinct ids', () {
    final (c, _) = _controller();
    final rules = [
      DmnRule(
          id: c.newRuleId(),
          inputEntries: const ['1'],
          outputEntries: const ['"x"']),
      DmnRule(
          id: c.newRuleId(),
          inputEntries: const ['2'],
          outputEntries: const ['"y"']),
    ];
    expect(rules[0].id == rules[1].id, isFalse);
    c.appendRules(rules);
    expect(c.state.table!.rules.length, 4);
    c.appendRules(const []);
    c.undo();
    expect(c.state.table!.rules.length, 2);
  });

  test('initial load does not overwrite a newer seeded editor buffer', () async {
    final repository = _DelayedLoadDmnRepository();
    final controller = DmnController(repository, 't');
    await repository.loadStarted.future;

    controller.seed(_table().copyWith(name: 'Newer editor buffer'));
    repository.loadCompletion.complete(_table().copyWith(name: 'Stale server load'));
    await Future<void>.delayed(Duration.zero);

    expect(controller.state.table!.name, 'Newer editor buffer');
    expect(controller.state.loading, isFalse);
    expect(controller.state.error, isNull);
    expect(controller.state.dirty, isFalse);
  });

  test('save completion does not overwrite edits made while saving', () async {
    final repository = _DelayedSaveDmnRepository();
    final controller = DmnController(repository, '');
    controller.seed(_table());

    final saveFuture = controller.save();
    expect(controller.state.saving, isTrue);
    expect(repository.submittedTable!.name, 'Risk');

    controller.renameTable('Risk - updated');
    expect(controller.state.dirty, isTrue);

    repository.completion.complete(repository.submittedTable!);
    expect(await saveFuture, isFalse);

    expect(controller.state.table!.name, 'Risk - updated');
    expect(controller.state.dirty, isTrue);
    expect(controller.state.saving, isFalse);
  });

  test('save failure is ignored after the draft changes', () async {
    final repository = _DelayedFailingSaveDmnRepository();
    final controller = DmnController(repository, '');
    controller.seed(_table());

    final saveFuture = controller.save();
    expect(controller.state.saving, isTrue);
    expect(controller.state.error, isNull);

    controller.renameTable('Risk - updated');
    repository.completion.completeError(StateError('stale save failure'));
    expect(await saveFuture, isFalse);

    expect(controller.state.table!.name, 'Risk - updated');
    expect(controller.state.dirty, isTrue);
    expect(controller.state.saving, isFalse);
    expect(controller.state.error, isNull);
  });

  test('validation result is ignored after the draft changes', () async {
    final completion = Completer<ValidationReport>();
    final repository = FakeDmnRepository(
      onValidate: (_) => completion.future,
    );
    final controller = DmnController(repository, '');
    controller.seed(_table());

    final validation = controller.validate();
    controller.renameTable('Risk - changed');
    completion.complete(
      const ValidationReport(valid: true, items: []),
    );
    await validation;

    expect(controller.state.table!.name, 'Risk - changed');
    expect(controller.state.report, isNull);
    expect(controller.state.dirty, isTrue);
  });

  test('publish result does not mark a newer draft as published', () async {
    final repository = _DelayedPublishDmnRepository();
    final controller = DmnController(repository, '');
    controller.seed(_table());

    final publishing = controller.publish();
    await Future<void>.delayed(Duration.zero);
    expect(repository.publishStarted, isTrue);
    expect(controller.state.saving, isTrue);

    controller.renameTable('Risk - changed');
    repository.publishCompletion.complete(7);
    await publishing;

    expect(controller.state.table!.name, 'Risk - changed');
    expect(controller.state.dirty, isTrue);
    expect(controller.state.publishedVersion, isNull);
    expect(controller.state.saving, isFalse);
  });
}

class _DelayedSaveDmnRepository extends FakeDmnRepository {
  final Completer<DmnDecisionTable> completion =
      Completer<DmnDecisionTable>();
  DmnDecisionTable? submittedTable;

  @override
  Future<DmnDecisionTable> saveTable(DmnDecisionTable table) {
    submittedTable = table;
    return completion.future;
  }
}

class _DelayedFailingSaveDmnRepository extends FakeDmnRepository {
  final Completer<DmnDecisionTable> completion =
      Completer<DmnDecisionTable>();

  @override
  Future<DmnDecisionTable> saveTable(DmnDecisionTable table) {
    return completion.future;
  }
}

class _DelayedPublishDmnRepository extends FakeDmnRepository {
  final Completer<int> publishCompletion = Completer<int>();
  bool publishStarted = false;

  @override
  Future<int> publishTable(String id) {
    publishStarted = true;
    return publishCompletion.future;
  }
}

class _DelayedLoadDmnRepository extends FakeDmnRepository {
  final Completer<void> loadStarted = Completer<void>();
  final Completer<DmnDecisionTable> loadCompletion =
      Completer<DmnDecisionTable>();

  @override
  Future<DmnDecisionTable> loadTable(String id) {
    if (!loadStarted.isCompleted) loadStarted.complete();
    return loadCompletion.future;
  }
}
