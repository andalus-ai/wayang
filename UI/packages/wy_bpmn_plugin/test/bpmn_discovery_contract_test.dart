import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn_openapi.dart';
import 'package:wy_bpmn_plugin/bpmn_soap.dart';

void main() {
  group('BPMN OpenAPI discovery', () {
    test('builds a credential-free request from spec and filters', () {
      expect(
        bpmnOpenApiDiscoveryRequest({
          'specUrl': ' https://example.test/openapi.json ',
          'spec': 'ignored',
          'includeTags': ['public'],
          'headers': {'Authorization': 'secret'},
          'baseUrl': 'https://private.test',
        }),
        {
          'connector': 'openapi',
          'config': {
            'specUrl': 'https://example.test/openapi.json',
            'includeTags': ['public'],
          },
        },
      );
      expect(bpmnOpenApiDiscoveryRequest({'headers': {'x': 'y'}}), isNull);
    });

    test('parses operation schema and enables only its mutating method', () {
      final result = BpmnOpenApiDiscoveryResult.fromJson({
        'title': 'Inventory',
        'warnings': ['One path was skipped'],
        'operations': [
          {
            'name': 'deleteItem',
            'method': 'delete',
            'path': '/items/{id}',
            'inputSchema': {
              'type': 'object',
              'properties': {'id': {'type': 'string'}},
              'required': ['id'],
            },
          },
        ],
      });
      final operation = result.operations.single;
      expect(operation.method, 'DELETE');
      expect(operation.args, ['id']);
      expect(operation.required, ['id']);
      expect(operation.changesData, isTrue);
      expect(
        withBpmnOpenApiOperation({'methods': ['GET']}, operation)['methods'],
        ['GET', 'DELETE'],
      );
      expect(result.title, 'Inventory');
      expect(result.warnings, ['One path was skipped']);
    });
  });

  group('BPMN SOAP discovery', () {
    test('builds a request from WSDL and selected endpoint only', () {
      expect(
        bpmnSoapDiscoveryRequest({
          'wsdl': ' https://example.test/service?wsdl ',
          'endpoint': ' https://example.test/service ',
          'port': 'PublicPort',
          'username': 'secret',
        }),
        {
          'connector': 'soap',
          'config': {
            'wsdl': 'https://example.test/service?wsdl',
            'endpoint': 'https://example.test/service',
            'port': 'PublicPort',
          },
        },
      );
      expect(bpmnSoapDiscoveryRequest({'wsdl': ' '}), isNull);
    });

    test('parses operations and adds selection to the allow-list once', () {
      final result = BpmnSoapDiscoveryResult.fromJson({
        'endpoint': 'https://example.test/service',
        'operations': [
          {
            'name': 'GetStatus',
            'soapAction': 'urn:GetStatus',
            'style': 'document',
            'input': ['id'],
          },
        ],
      });
      expect(result.endpoint, 'https://example.test/service');
      expect(result.operations.single.input, ['id']);
      expect(
        withBpmnSoapOperation(
          {'allowedOperations': ['Ping']},
          'GetStatus',
        )['allowedOperations'],
        ['Ping', 'GetStatus'],
      );
      expect(
        withBpmnSoapOperation(
          {'allowedOperations': ['GetStatus']},
          'GetStatus',
        )['allowedOperations'],
        ['GetStatus'],
      );
    });
  });
}
