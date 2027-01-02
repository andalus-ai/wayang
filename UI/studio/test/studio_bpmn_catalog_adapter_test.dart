import 'package:flutter_test/flutter_test.dart';
import 'package:http/testing.dart';
import 'package:http/http.dart' as http;
import 'package:wy_bpmn_plugin/bpmn_catalog.dart';

import 'package:wy_network/api/api_client.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_catalog_adapter.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';

void main() {
  test('catalog adapter lists process summaries scoped to the active project',
      () async {
    final client = MockClient((request) async {
      expect(request.method, 'GET');
      expect(request.url.path, '/api/v1/definitions/process');
      expect(request.url.queryParameters['projectId'], 'project-a');
      return http.Response(
        '[{"id":"orders","name":"Orders","hasDraft":true,"latestVersion":2,"projectId":"project-a"}]',
        200,
        headers: {'content-type': 'application/json'},
      );
    });
    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'https://wayang.example'),
          client: client),
    );
    final adapter =
        StudioBpmnCatalogAdapter(repository, projectId: 'project-a');

    final processes = await adapter.listProcesses();

    expect(processes, hasLength(1));
    expect(processes.single, isA<BpmnProcessSummary>());
    expect(processes.single.id, 'orders');
    expect(processes.single.name, 'Orders');
    expect(processes.single.hasDraft, isTrue);
    expect(processes.single.latestVersion, 2);
    expect(processes.single.projectId, 'project-a');
  });

  test('explicit project overrides the adapter default project', () async {
    final client = MockClient((request) async {
      expect(request.url.queryParameters['projectId'], 'project-b');
      return http.Response('[]', 200,
          headers: {'content-type': 'application/json'});
    });
    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'https://wayang.example'),
          client: client),
    );
    final adapter =
        StudioBpmnCatalogAdapter(repository, projectId: 'project-a');

    expect(await adapter.listProcesses(projectId: 'project-b'), isEmpty);
  });

  test('catalog adapter deletes only the process draft', () async {
    final client = MockClient((request) async {
      expect(request.method, 'DELETE');
      expect(request.url.path, '/api/v1/definitions/process/orders/draft');
      return http.Response('', 204);
    });
    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'https://wayang.example'),
          client: client),
    );
    final adapter = StudioBpmnCatalogAdapter(repository);

    await adapter.deleteDraft('orders');
  });

  test('catalog adapter translates host API errors to catalog errors',
      () async {
    final client = MockClient((request) async => http.Response(
          '{"code":"PROCESS_NOT_FOUND","message":"Process does not exist","details":["orders"]}',
          404,
          headers: {'content-type': 'application/json'},
        ));
    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'https://wayang.example'),
          client: client),
    );
    final adapter = StudioBpmnCatalogAdapter(repository);

    await expectLater(
      adapter.listProcesses(projectId: 'project-a'),
      throwsA(
        isA<BpmnCatalogException>().having(
          (error) => error.message,
          'message',
          'Process does not exist\norders',
        ),
      ),
    );
  });
}
