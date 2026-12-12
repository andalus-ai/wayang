import 'package:flutter/foundation.dart' show visibleForTesting;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/legacy.dart';

export '../dmn_controller.dart' show DmnController, DmnEditorState, dmnControllerProvider;


/// Summaries of the decision definitions (id + name); a table is loaded in full when opened.
final decisionTablesProvider =
    FutureProvider.autoDispose<List<DefinitionSummary>>((ref) {
      return ref.watch(definitionsProvider(DefinitionKind.decision).future);
    });

final activeDecisionTableIdProvider = StateProvider<String?>((ref) => null);

/// Heuristic pairwise overlap warnings for the currently-open table —
/// recomputed client-side (cheap, pure function) rather than round-tripping
/// to the repository on every keystroke.
final decisionTableOverlapsProvider =
    Provider.family<List<DmnOverlapWarning>, DmnDecisionTable?>((ref, table) {
      if (table == null || table.hitPolicy != DmnHitPolicy.unique)
        return const [];
      return detectRuleOverlaps(table);
    });

/// The text typed in the rule filter box of a table; kept per table while the editor is open.
final dmnRuleFilterProvider = StateProvider.autoDispose.family<String, String>(
  (ref, tableId) => '',
);


/// New/duplicate/rename/delete for the table picker — mirrors
/// [BpmnDiagramActions]; a list-level concern separate from [DmnController]
/// which only edits one table.
class DmnTableActions {
  DmnTableActions(this.ref);
  final Ref ref;

  Future<void> createNew(String name) async {
    final repo = ref.read(repositoryProvider);
    final id = IdGen.next('decision');
    final table = DmnDecisionTable(
      id: id,
      name: name,
      projectId: ref.read(activeProjectIdProvider),
      inputs: const [
        DmnColumn(
          id: 'in1',
          label: 'Input',
          expression: 'input',
          type: DmnType.string,
        ),
      ],
      outputs: const [
        DmnColumn(id: 'out1', label: 'Result', type: DmnType.string),
      ],
      rules: const [
        DmnRule(id: 'r1', inputEntries: ['-'], outputEntries: ['""']),
      ],
    );
    await repo.saveTable(table);
    ref.invalidate(decisionTablesProvider);
    ref.read(activeDecisionTableIdProvider.notifier).state = id;
  }

  Future<void> duplicate(DmnDecisionTable source) async {
    final repo = ref.read(repositoryProvider);
    final id = IdGen.next('decision');
    final copy = DmnDecisionTable(
      id: id,
      name: '${source.name} (copy)',
      hitPolicy: source.hitPolicy,
      collectAggregator: source.collectAggregator,
      inputs: source.inputs,
      outputs: source.outputs,
      rules: source.rules,
      projectId: source.projectId,
    );
    await repo.saveTable(copy);
    ref.invalidate(decisionTablesProvider);
    ref.read(activeDecisionTableIdProvider.notifier).state = id;
  }

  Future<void> rename(DmnDecisionTable table, String newName) async {
    await ref.read(repositoryProvider).saveTable(table.copyWith(name: newName));
    ref.invalidate(decisionTablesProvider);
  }

  /// Deletes the *draft*. Published versions are immutable and stay (a process may reference them).
  Future<void> deleteDraft(String id, List<DefinitionSummary> remaining) async {
    await ref.read(repositoryProvider).deleteDraft(DefinitionKind.decision, id);
    ref.invalidate(decisionTablesProvider);
    final others = remaining.where((t) => t.id != id).toList();
    ref.read(activeDecisionTableIdProvider.notifier).state = others.isNotEmpty
        ? others.first.id
        : null;
  }
}

final dmnTableActionsProvider = Provider((ref) => DmnTableActions(ref));
