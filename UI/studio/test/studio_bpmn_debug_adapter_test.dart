import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:wy_bpmn_plugin/bpmn_debug.dart';

import 'package:wy_network/api/api_client.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_debug_adapter.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';

void main() {
  const config = ApiConfig(baseUrl: 'https://wayang.test');

  test('maps process runs to plugin-owned summaries', () async {
    final client = MockClient((request) async {
      expect(request.method, 'GET');
      expect(request.url.path, '/api/v1/runs');
      expect(request.url.queryParameters, {
        'processId': 'orders',
        'limit': '20',
      });
      return http.Response(
        jsonEncode([
          {
            'id': 'run-1',
            'processId': 'orders',
            'version': 4,
            'status': 'WAITING',
            'startedAt': '2026-12-12T08:00:00Z',
          },
        ]),
        200,
        headers: {'content-type': 'application/json'},
      );
    });
    final adapter = StudioBpmnDebugAdapter(
      repository: WayangRepository(ApiClient(config, client: client)),
      config: config,
    );

    final runs = await adapter.listRuns('orders');

    expect(runs, hasLength(1));
    expect(runs.single.id, 'run-1');
    expect(runs.single.status, BpmnRunStatus.waiting);
    expect(runs.single.startedAt, DateTime.utc(2026, 12, 12, 8));
  });

  test('maps persisted run detail and waiting tasks', () async {
    final client = MockClient((request) async {
      expect(request.url.path, '/api/v1/runs/run-1');
      return http.Response(
        jsonEncode({
          'id': 'run-1',
          'processId': 'orders',
          'version': 4,
          'status': 'WAITING',
          'variables': {'review.approved': false},
          'executedNodes': ['start', 'review'],
          'waiting': [
            {
              'token': 'task-1',
              'runId': 'run-1',
              'nodeId': 'review',
              'kind': 'human',
              'title': 'Review order',
              'messageName': 'order.review',
            },
          ],
        }),
        200,
        headers: {'content-type': 'application/json'},
      );
    });
    final adapter = StudioBpmnDebugAdapter(
      repository: WayangRepository(ApiClient(config, client: client)),
      config: config,
    );

    final run = await adapter.getRun('run-1');

    expect(run.status, BpmnRunStatus.waiting);
    expect(run.executedNodes, ['start', 'review']);
    expect(run.variables['review.approved'], false);
    expect(run.waiting.single.nodeId, 'review');
    expect(run.waiting.single.messageName, 'order.review');
  });

  test('maps draft test-run results and sends only requested mocks', () async {
    final client = MockClient((request) async {
      expect(request.method, 'POST');
      expect(request.url.path, '/api/v1/test-runs');
      expect(jsonDecode(request.body), {
        'processId': 'orders',
        'input': {'orderId': 'o-1'},
        'connectors': {
          'inventory': {'available': true}
        },
      });
      return http.Response(
        jsonEncode({
          'processId': 'orders',
          'status': 'COMPLETED',
          'steps': [
            {
              'nodeId': 'start',
              'outcome': 'COMPLETED',
              'outputs': {'accepted': true},
            },
            {
              'nodeId': 'unused',
              'outcome': 'SKIPPED',
              'outputs': {},
            },
          ],
          'variables': {'accepted': true},
          'calls': [
            {
              'kind': 'connector',
              'name': 'inventory',
              'config': {'operation': 'check'},
              'inputs': {'sku': 'A-1'},
            },
          ],
          'waiting': [],
          'notes': ['All external calls were mocked.'],
        }),
        200,
        headers: {'content-type': 'application/json'},
      );
    });
    final adapter = StudioBpmnDebugAdapter(
      repository: WayangRepository(ApiClient(config, client: client)),
      config: config,
    );

    final result = await adapter.testRun(const BpmnTestRunRequest(
      processId: 'orders',
      input: {'orderId': 'o-1'},
      connectors: {
        'inventory': {'available': true}
      },
    ));

    expect(result.executed, ['start']);
    expect(result.outputsOf('start'), {'accepted': true});
    expect(result.calls.single.name, 'inventory');
    expect(result.calls.single.inputs, {'sku': 'A-1'});
    expect(result.notes, ['All external calls were mocked.']);
  });
}
