import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn_catalog.dart';

class _FakeCatalog implements BpmnCatalogPort {
  _FakeCatalog(this.processes);

  final List<BpmnProcessSummary> processes;
  String? deletedId;

  @override
  Future<List<BpmnProcessSummary>> listProcesses({String? projectId}) async =>
      processes
          .where((process) =>
              projectId == null || process.projectId == projectId)
          .toList();

  @override
  Future<void> deleteDraft(String id) async {
    deletedId = id;
  }
}

void main() {
  test('summary distinguishes draft-only and published processes', () {
    const draft = BpmnProcessSummary(
      id: 'draft',
      name: 'Draft',
      hasDraft: true,
      latestVersion: 0,
    );
    const published = BpmnProcessSummary(
      id: 'published',
      name: 'Published',
      hasDraft: false,
      latestVersion: 2,
    );

    expect(draft.isPublished, isFalse);
    expect(published.isPublished, isTrue);
  });

  test('catalog supports project-scoped listing and draft deletion', () async {
    final catalog = _FakeCatalog(const [
      BpmnProcessSummary(
        id: 'one',
        name: 'One',
        hasDraft: true,
        latestVersion: 0,
        projectId: 'p1',
      ),
      BpmnProcessSummary(
        id: 'two',
        name: 'Two',
        hasDraft: false,
        latestVersion: 1,
        projectId: 'p2',
      ),
    ]);

    expect(
      (await catalog.listProcesses(projectId: 'p1'))
          .map((process) => process.id),
      ['one'],
    );
    await catalog.deleteDraft('one');
    expect(catalog.deletedId, 'one');
  });
}
