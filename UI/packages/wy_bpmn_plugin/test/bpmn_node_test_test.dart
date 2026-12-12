import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn_node_test.dart';

void main() {
  group('canTestBpmnNode', () {
    test('offers only known read-only operations', () {
      expect(canTestBpmnNode({'connector': 'http', 'method': 'get'}), isTrue);
      expect(canTestBpmnNode({'connector': 'http', 'method': 'POST'}), isFalse);
      expect(
        canTestBpmnNode({'connector': 'github', 'operation': 'listIssues'}),
        isTrue,
      );
      expect(
        canTestBpmnNode({'connector': 'github', 'operation': 'createIssue'}),
        isFalse,
      );
      expect(canTestBpmnNode({'connector': 'unknown'}), isFalse);
    });
  });

  group('bpmnNodeTestRequest', () {
    test('keeps connector config and excludes execution-only properties', () {
      final request = bpmnNodeTestRequest(
        {
          'connector': 'http',
          'method': 'GET',
          'url': 'https://example.test',
          'inputMapping': {'id': 'vars.id'},
          'outputMapping': {'result': 'result'},
          'retries': 3,
          'timeoutMs': 5000,
        },
        {'id': 42},
        confirmed: true,
      );

      expect(request.connector, 'http');
      expect(request.config, {
        'method': 'GET',
        'url': 'https://example.test',
        'timeoutMs': 5000,
      });
      expect(request.inputs, {'id': 42});
      expect(request.confirmed, isTrue);
      expect(request.toJson(), {
        'connector': 'http',
        'config': {
          'method': 'GET',
          'url': 'https://example.test',
          'timeoutMs': 5000,
        },
        'inputs': {'id': 42},
        'confirm': true,
      });
    });
  });
}
