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

    await container.read(dmnTableActionsProvider).deleteDraft(
      'source',
      const [
        DmnTableSummary(
          id: 'remaining',
          name: 'Remaining',
          hasDraft: true,
          latestVersion: 0,
        ),
      ],
    );
    expect(catalog.deletedId, 'source');
    expect(container.read(activeDecisionTableIdProvider), 'remaining');
  });
}
