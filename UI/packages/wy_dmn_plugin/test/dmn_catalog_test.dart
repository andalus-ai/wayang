import 'package:flutter_test/flutter_test.dart';
import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn_catalog.dart';

class _FakeCatalog implements DmnCatalogPort {
  _FakeCatalog(this.tables);

  final List<DmnTableSummary> tables;
  String? deletedId;

  @override
  Future<List<DmnTableSummary>> listTables() async => tables;

  @override
  Future<DmnTableSummary> createTable(String name) async {
    final table = DmnTableSummary(
      id: 'created-${tables.length}',
      name: name,
      hasDraft: true,
      latestVersion: 0,
    );
    tables.add(table);
    return table;
  }

  @override
  Future<DmnTableSummary> duplicateTable(DmnDecisionTable source) async {
    final table = DmnTableSummary(
      id: 'duplicate-${source.id}',
      name: '${source.name} copy',
      hasDraft: true,
      latestVersion: 0,
    );
    tables.add(table);
    return table;
  }

  @override
  Future<void> renameTable(DmnDecisionTable table, String newName) async {}

  @override
  Future<void> deleteDraft(String id) async {
    deletedId = id;
  }
}

void main() {
  test('summary distinguishes draft-only and published tables', () {
    const draft = DmnTableSummary(
      id: 'draft',
      name: 'Draft',
      hasDraft: true,
      latestVersion: 0,
    );
    const published = DmnTableSummary(
      id: 'published',
      name: 'Published',
      hasDraft: false,
      latestVersion: 3,
    );

    expect(draft.isPublished, isFalse);
    expect(published.isPublished, isTrue);
  });

  test('catalog port supports listing and draft deletion', () async {
    final catalog = _FakeCatalog([
      const DmnTableSummary(
        id: 'one',
        name: 'One',
        hasDraft: true,
        latestVersion: 0,
        projectId: 'p1',
      ),
      const DmnTableSummary(
        id: 'two',
        name: 'Two',
        hasDraft: false,
        latestVersion: 2,
        projectId: 'p2',
      ),
    ]);

    expect(
      (await catalog.listTables()).map((table) => table.id),
      ['one', 'two'],
    );
    await catalog.deleteDraft('one');
    expect(catalog.deletedId, 'one');
  });
}
