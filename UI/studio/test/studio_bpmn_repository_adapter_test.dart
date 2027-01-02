import 'package:flutter_test/flutter_test.dart';
import 'package:http/testing.dart';
import 'package:http/http.dart' as http;
import 'package:wy_bpmn_plugin/bpmn_repository.dart';

import 'package:wy_network/api/api_client.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_repository_adapter.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';

void main() {
  test('Studio adapter exports BPMN through the host repository', () async {
    final client = MockClient((request) async {
      expect(request.method, 'GET');
      expect(request.url.path, '/api/v1/definitions/process/orders/bpmn');
      expect(request.headers['Accept'], 'application/xml');
      return http.Response('<definitions id="orders" />', 200);
    });
    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'https://wayang.example'),
          client: client),
    );
    final adapter = StudioBpmnRepositoryAdapter(repository);

    expect(await adapter.exportBpmn('orders'), '<definitions id="orders" />');
  });

  test('Studio adapter translates host API failures to plugin-owned errors',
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
    final adapter = StudioBpmnRepositoryAdapter(repository);

    await expectLater(
      adapter.exportBpmn('orders'),
      throwsA(
        isA<BpmnRepositoryException>().having(
          (error) => error.message,
          'message',
          'Process does not exist\norders',
        ),
      ),
    );
  });
}
