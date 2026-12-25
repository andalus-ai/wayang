import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn_catalog.dart';
import 'package:wy_dmn_plugin/provider/dmn_catalog_provider.dart';
import 'package:wy_dmn_plugin/provider/dmn_provider.dart';

class _FakeCatalog implements DmnCatalogPort {
  final tables = <DmnTableSummary>[];
  String? deletedId;
  String? renamedId;
  String? renamedTo;

  @override
  Future<List<DmnTableSummary>> listTables() async => tables;

  @override
  Future<DmnTableSummary> createTable(String name) async {
    const table = DmnTableSummary(
      id: 'created',
      name: 'New table',
      hasDraft: true,
      latestVersion: 0,
    );
    tables.add(table);
    return table;
  }

  @override
  Future<DmnTableSummary> duplicateTable(DmnDecisionTable source) async {
    const copy = DmnTableSummary(
      id: 'copy',
      name: 'Source (copy)',
      hasDraft: true,
      latestVersion: 0,
    );
    tables.add(copy);
    return copy;
  }

  @override
  Future<void> renameTable(DmnDecisionTable table, String newName) async {
    renamedId = table.id;
    renamedTo = newName;
  }

  @override
  Future<void> deleteDraft(String id) async {
    deletedId = id;
  }
}

void main() {
  test('table actions delegate to the host catalog capability', () async {
    final catalog = _FakeCatalog();
    final container = ProviderContainer(
      overrides: [dmnCatalogPortProvider.overrideWithValue(catalog)],
    );
    addTearDown(container.dispose);

    await container.read(dmnTableActionsProvider).createNew('New table');
    expect(container.read(activeDecisionTableIdProvider), 'created');

    const source = DmnDecisionTable(id: 'source', name: 'Source');
    await container.read(dmnTableActionsProvider).duplicate(source);
    expect(container.read(activeDecisionTableIdProvider), 'copy');

    await container.read(dmnTableActionsProvider).rename(source, 'Renamed');
    expect(catalog.renamedId, 'source');
    expect(catalog.renamedTo, 'Renamed');

    await container.read(dmnTableActionsProvider).deleteDraft('source');
    expect(catalog.deletedId, 'source');
    // Deleting a non-active table must not steal the user's current selection.
    expect(container.read(activeDecisionTableIdProvider), 'copy');

    container.read(activeDecisionTableIdProvider.notifier).state = 'source';
    await container.read(dmnTableActionsProvider).deleteDraft('source');
    expect(container.read(activeDecisionTableIdProvider), isNull);
  });

  test('create completion does not override a newer table selection', () async {
    final catalog = _DelayedCreateCatalog();
    final container = ProviderContainer(
      overrides: [dmnCatalogPortProvider.overrideWithValue(catalog)],
    );
    addTearDown(container.dispose);

    final creating = container.read(dmnTableActionsProvider).createNew('New');
    container.read(activeDecisionTableIdProvider.notifier).state = 'user-choice';
    catalog.createCompletion.complete(
      const DmnTableSummary(
        id: 'created',
        name: 'New',
        hasDraft: true,
        latestVersion: 0,
      ),
    );
    await creating;

    expect(container.read(activeDecisionTableIdProvider), 'user-choice');
  });

  test('delete completion preserves a different selection made in flight', () async {
    final catalog = _DelayedDeleteCatalog();
    final container = ProviderContainer(
      overrides: [dmnCatalogPortProvider.overrideWithValue(catalog)],
    );
    addTearDown(container.dispose);
    container.read(activeDecisionTableIdProvider.notifier).state = 'deleted';

    final deleting = container.read(dmnTableActionsProvider).deleteDraft('deleted');
    container.read(activeDecisionTableIdProvider.notifier).state = 'other';
    catalog.deleteCompletion.complete();
    await deleting;

    expect(container.read(activeDecisionTableIdProvider), 'other');
  });

  test('duplicate completion does not override a newer table selection', () async {
    final catalog = _DelayedDuplicateCatalog();
    final container = ProviderContainer(
      overrides: [dmnCatalogPortProvider.overrideWithValue(catalog)],
    );
    addTearDown(container.dispose);
    container.read(activeDecisionTableIdProvider.notifier).state = 'source';

    const source = DmnDecisionTable(id: 'source', name: 'Source');
    final duplicating = container.read(dmnTableActionsProvider).duplicate(source);
    container.read(activeDecisionTableIdProvider.notifier).state = 'user-choice';
    catalog.duplicateCompletion.complete(
      const DmnTableSummary(
        id: 'copy',
        name: 'Source (copy)',
        hasDraft: true,
        latestVersion: 0,
      ),
    );
    await duplicating;

    expect(container.read(activeDecisionTableIdProvider), 'user-choice');
  });

  test('only the latest table selection request may complete', () {
    final catalog = _FakeCatalog();
    final container = ProviderContainer(
      overrides: [dmnCatalogPortProvider.overrideWithValue(catalog)],
    );
    addTearDown(container.dispose);
    container.read(activeDecisionTableIdProvider.notifier).state = 'current';
    final actions = container.read(dmnTableActionsProvider);

    final staleRequest = actions.beginSelectionRequest();
    final latestRequest = actions.beginSelectionRequest();

    expect(
      actions.completeSelectionRequest(
        requestRevision: staleRequest,
        expectedCurrentId: 'current',
        targetId: 'stale-target',
      ),
      isFalse,
    );
    expect(container.read(activeDecisionTableIdProvider), 'current');

    expect(
      actions.completeSelectionRequest(
        requestRevision: latestRequest,
        expectedCurrentId: 'current',
        targetId: 'latest-target',
      ),
      isTrue,
    );
    expect(container.read(activeDecisionTableIdProvider), 'latest-target');
  });

  test('table switch is rejected if active selection changed while pending', () {
    final catalog = _FakeCatalog();
    final container = ProviderContainer(
      overrides: [dmnCatalogPortProvider.overrideWithValue(catalog)],
    );
    addTearDown(container.dispose);
    container.read(activeDecisionTableIdProvider.notifier).state = 'current';
    final actions = container.read(dmnTableActionsProvider);
    final request = actions.beginSelectionRequest();

    container.read(activeDecisionTableIdProvider.notifier).state = 'other';

    expect(
      actions.completeSelectionRequest(
        requestRevision: request,
        expectedCurrentId: 'current',
        targetId: 'stale-target',
      ),
      isFalse,
    );
    expect(container.read(activeDecisionTableIdProvider), 'other');
  });

}

class _DelayedCreateCatalog extends _FakeCatalog {
  final createCompletion = Completer<DmnTableSummary>();

  @override
  Future<DmnTableSummary> createTable(String name) => createCompletion.future;
}

class _DelayedDuplicateCatalog extends _FakeCatalog {
  final duplicateCompletion = Completer<DmnTableSummary>();

  @override
  Future<DmnTableSummary> duplicateTable(DmnDecisionTable source) =>
      duplicateCompletion.future;
}

class _DelayedDeleteCatalog extends _FakeCatalog {
  final deleteCompletion = Completer<void>();

  @override
  Future<void> deleteDraft(String id) => deleteCompletion.future;
}
