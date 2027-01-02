import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';

import 'package:wy_network/api/api_client.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_lifecycle_adapter.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';

void main() {
  test('create persists a new process as its first draft without If-Match',
      () async {
    final client = MockClient((request) async {
      expect(request.method, 'PUT');
      expect(request.url.path,
          matches(r'^/api/v1/definitions/process/[^/]+/draft$'));
      expect(request.headers.containsKey('if-match'), isFalse);
      final document = jsonDecode(request.body) as Map<String, dynamic>;
      expect(document['name'], 'New orders');
      expect((document['studio'] as Map)['projectId'], 'project-a');
      final id = request.url.path.split('/')[5];
      expect(document['id'], id);
      return _storedDraft(id, document);
    });
    final adapter = _adapter(client);

    final created = await adapter.createProcess(
      name: 'New orders',
      projectId: 'project-a',
    );

    expect(created.id, isNotEmpty);
    expect(created.name, 'New orders');
    expect(created.projectId, 'project-a');
    expect(created.revision, 1);
  });

  test('import converts BPMN XML and persists it under a new process identity',
      () async {
    var importCalled = false;
    final client = MockClient((request) async {
      if (request.method == 'POST') {
        importCalled = true;
        expect(request.url.path, '/api/v1/definitions/process/import-bpmn');
        expect(request.body, '<definitions/>');
        return http.Response(
          jsonEncode({
            'id': 'source-id',
            'name': 'Imported orders',
            'elements': [],
            'flows': [],
          }),
          200,
          headers: {'content-type': 'application/json'},
        );
      }
      expect(importCalled, isTrue);
      expect(request.method, 'PUT');
      expect(request.url.path,
          matches(r'^/api/v1/definitions/process/[^/]+/draft$'));
      final document = jsonDecode(request.body) as Map<String, dynamic>;
      expect(document['id'], isNot('source-id'));
      expect(document['name'], 'Orders from XML');
      expect((document['studio'] as Map)['projectId'], 'project-a');
      return _storedDraft(document['id'] as String, document);
    });
    final adapter = _adapter(client);

    final imported = await adapter.importProcess(
      '<definitions/>',
      name: 'Orders from XML',
      projectId: 'project-a',
    );

    expect(imported.name, 'Orders from XML');
    expect(imported.projectId, 'project-a');
    expect(imported.revision, 1);
  });

  test('duplicate creates a new identity while retaining diagram content',
      () async {
    final client = MockClient((request) async {
      expect(request.method, 'PUT');
      final document = jsonDecode(request.body) as Map<String, dynamic>;
      expect(document['id'], isNot('orders'));
      expect(document['name'], 'Copy of Orders');
      expect((document['elements'] as List), hasLength(1));
      return _storedDraft(document['id'] as String, document);
    });
    final adapter = _adapter(client);

    final copy = await adapter.duplicateProcess(_sourceDiagram());

    expect(copy.id, isNot('orders'));
    expect(copy.name, 'Copy of Orders');
    expect(copy.projectId, 'project-a');
    expect(copy.nodes, hasLength(1));
    expect(copy.revision, 1);
  });

  test('rename saves against the existing draft revision', () async {
    final client = MockClient((request) async {
      expect(request.method, 'PUT');
      expect(request.url.path, '/api/v1/definitions/process/orders/draft');
      expect(request.headers['if-match'], '7');
      final document = jsonDecode(request.body) as Map<String, dynamic>;
      expect(document['id'], 'orders');
      expect(document['name'], 'Renamed orders');
      return _storedDraft('orders', document, revision: 8);
    });
    final adapter = _adapter(client);

    final renamed = await adapter.renameProcess(
      _sourceDiagram(revision: 7),
      'Renamed orders',
    );

    expect(renamed.id, 'orders');
    expect(renamed.name, 'Renamed orders');
    expect(renamed.revision, 8);
  });
}

StudioBpmnLifecycleAdapter _adapter(http.Client client) {
  return StudioBpmnLifecycleAdapter(
    WayangRepository(
      ApiClient(
        const ApiConfig(baseUrl: 'https://wayang.example'),
        client: client,
      ),
    ),
  );
}

http.Response _storedDraft(
  String id,
  Map<String, dynamic> document, {
  int revision = 1,
}) =>
    http.Response(
      jsonEncode({
        'kind': 'process',
        'id': id,
        'version': 0,
        'revision': revision,
        'document': document,
      }),
      200,
      headers: {'content-type': 'application/json'},
    );

BpmnDiagram _sourceDiagram({int? revision}) => BpmnDiagram(
      id: 'orders',
      name: 'Orders',
      revision: revision,
      projectId: 'project-a',
      nodes: const {
        'start': BpmnNode(
          id: 'start',
          type: BpmnElementType.startEvent,
          x: 10,
          y: 20,
          label: 'Start',
        ),
      },
    );
