import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/legacy.dart';

import '../dmn.dart';
import '../dmn_catalog.dart';
import 'dmn_catalog_provider.dart';

export '../dmn_controller.dart'
    show DmnController, DmnEditorState, dmnControllerProvider;

final decisionTablesProvider =
    FutureProvider.autoDispose<List<DmnTableSummary>>((ref) {
  return ref.watch(dmnCatalogPortProvider).listTables();
});

final activeDecisionTableIdProvider = StateProvider<String?>((ref) => null);

final decisionTableOverlapsProvider =
    Provider.family<List<DmnOverlapWarning>, DmnDecisionTable?>((ref, table) {
  if (table == null || table.hitPolicy != DmnHitPolicy.unique) {
    return const [];
  }
  return detectRuleOverlaps(table);
});

final dmnRuleFilterProvider = StateProvider.autoDispose.family<String, String>(
  (ref, tableId) => '',
);

/// Table-picker operations use the catalog capability, never a host repository.
class DmnTableActions {
  DmnTableActions(this.ref);

  final Ref ref;

  Future<void> createNew(String name) async {
    final created = await ref.read(dmnCatalogPortProvider).createTable(name);
    ref.invalidate(decisionTablesProvider);
    ref.read(activeDecisionTableIdProvider.notifier).state = created.id;
  }

  Future<void> duplicate(DmnDecisionTable source) async {
    final copy = await ref.read(dmnCatalogPortProvider).duplicateTable(source);
    ref.invalidate(decisionTablesProvider);
    ref.read(activeDecisionTableIdProvider.notifier).state = copy.id;
  }

  Future<void> rename(DmnDecisionTable table, String newName) async {
    await ref.read(dmnCatalogPortProvider).renameTable(table, newName);
    ref.invalidate(decisionTablesProvider);
  }

  Future<void> deleteDraft(
    String id,
    List<DmnTableSummary> remaining,
  ) async {
    await ref.read(dmnCatalogPortProvider).deleteDraft(id);
    ref.invalidate(decisionTablesProvider);
    final others = remaining.where((table) => table.id != id).toList();
    ref.read(activeDecisionTableIdProvider.notifier).state =
        others.isNotEmpty ? others.first.id : null;
  }
}

final dmnTableActionsProvider = Provider((ref) => DmnTableActions(ref));
