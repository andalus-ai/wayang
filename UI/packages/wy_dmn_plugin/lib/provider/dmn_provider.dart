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

  int _selectionRequestRevision = 0;

  /// Starts a table-switch intent before any asynchronous dirty-editor prompt.
  int beginSelectionRequest() => ++_selectionRequestRevision;

  /// Applies a table switch only while this request is still the latest intent
  /// and the table from which it started is still selected.
  bool completeSelectionRequest({
    required int requestRevision,
    required String expectedCurrentId,
    required String targetId,
  }) {
    if (requestRevision != _selectionRequestRevision) return false;
    final activeId = ref.read(activeDecisionTableIdProvider);
    if ((activeId ?? expectedCurrentId) != expectedCurrentId) return false;
    ref.read(activeDecisionTableIdProvider.notifier).state = targetId;
    return true;
  }

  Future<void> createNew(String name) async {
    final activeIdBeforeRequest = ref.read(activeDecisionTableIdProvider);
    final created = await ref.read(dmnCatalogPortProvider).createTable(name);
    ref.invalidate(decisionTablesProvider);
    // Do not steal focus if the user selected another table while creation
    // was in flight.
    if (ref.read(activeDecisionTableIdProvider) == activeIdBeforeRequest) {
      ref.read(activeDecisionTableIdProvider.notifier).state = created.id;
    }
  }

  Future<void> duplicate(DmnDecisionTable source) async {
    final activeIdBeforeRequest = ref.read(activeDecisionTableIdProvider);
    final copy = await ref.read(dmnCatalogPortProvider).duplicateTable(source);
    ref.invalidate(decisionTablesProvider);
    if (ref.read(activeDecisionTableIdProvider) == activeIdBeforeRequest) {
      ref.read(activeDecisionTableIdProvider.notifier).state = copy.id;
    }
  }

  Future<void> rename(DmnDecisionTable table, String newName) async {
    await ref.read(dmnCatalogPortProvider).renameTable(table, newName);
    ref.invalidate(decisionTablesProvider);
  }

  Future<void> deleteDraft(String id) async {
    await ref.read(dmnCatalogPortProvider).deleteDraft(id);
    ref.invalidate(decisionTablesProvider);
    // Do not change focus if the user selected another table while deletion
    // was pending. A null selection lets the refreshed catalog resolve the
    // first remaining table.
    if (ref.read(activeDecisionTableIdProvider) == id) {
      ref.read(activeDecisionTableIdProvider.notifier).state = null;
    }
  }
}

final dmnTableActionsProvider = Provider((ref) => DmnTableActions(ref));
