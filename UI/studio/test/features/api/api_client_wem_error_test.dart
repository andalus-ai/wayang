import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:wy_network/api/api_client.dart';

void main() {
  group('WayangApiException WEM compatibility', () {
    test('continues to parse the legacy response without WEM metadata',
        () async {
      final client = ApiClient(
        const ApiConfig(baseUrl: 'https://example.test'),
        client: MockClient((_) async => http.Response(
              jsonEncode({
                'code': 'VALIDATION_FAILED',
                'message': 'Invalid workflow',
                'details': ['Node name is required'],
              }),
              422,
            )),
      );

      try {
        await client.getJson('/workflows');
        fail('Expected WayangApiException');
      } on WayangApiException catch (error) {
        expect(error.status, 422);
        expect(error.code, 'VALIDATION_FAILED');
        expect(error.message, 'Invalid workflow');
        expect(error.details, ['Node name is required']);
        expect(error.wemError, isNull);
        expect(error.isValidation, isTrue);
      }
    });

    test('parses structured WEM metadata and catalog defaults', () async {
      final client = ApiClient(
        const ApiConfig(baseUrl: 'https://example.test'),
        client: MockClient((_) async => http.Response(
              jsonEncode({
                'type': 'about:blank',
                'title': 'Validation failed',
                'status': 422,
                'code': 'WYG-VALD-002',
                'category': 'VALIDATION',
                'severity': 'WARNING',
                'retryable': false,
                'messageKey': 'errors.legacy.validationFailed',
                'traceId': 'trace-123',
                'correlationId': 'corr-456',
                'timestamp': '2026-12-20T08:00:00Z',
                'fieldErrors': [
                  {
                    'field': 'nodes[0].name',
                    'code': 'WYG-VALD-002',
                    'messageKey': 'errors.node.name.required',
                  },
                  {'field': 42, 'messageKey': 'errors.invalid'},
                ],
              }),
              422,
            )),
      );

      try {
        await client.getJson('/workflows');
        fail('Expected WayangApiException');
      } on WayangApiException catch (error) {
        expect(error.status, 422);
        expect(error.code, 'WYG-VALD-002');
        expect(error.message, 'Validation failed');
        expect(error.category, 'VALIDATION');
        expect(error.severity, 'WARNING');
        expect(error.retryable, isFalse);
        expect(error.traceId, 'trace-123');
        expect(error.correlationId, 'corr-456');
        expect(error.fieldErrors, hasLength(1));
        expect(error.fieldErrors.single.field, 'nodes[0].name');
        expect(error.wemError?.definition?.defaultHttpStatus, 422);
      }
    });

    test('uses registry defaults when optional WEM metadata is omitted',
        () async {
      final client = ApiClient(
        const ApiConfig(baseUrl: 'https://example.test'),
        client: MockClient((_) async => http.Response(
              jsonEncode(
                  {'code': 'WYG-AUTH-001', 'detail': 'Sign in required'}),
              401,
            )),
      );

      try {
        await client.getJson('/private');
        fail('Expected WayangApiException');
      } on WayangApiException catch (error) {
        expect(error.message, 'Sign in required');
        expect(error.category, 'AUTHENTICATION');
        expect(error.severity, 'WARNING');
        expect(error.retryable, isFalse);
        expect(error.isUnauthorized, isTrue);
      }
    });

    test('falls back safely for malformed non-JSON error bodies', () async {
      final client = ApiClient(
        const ApiConfig(baseUrl: 'https://example.test'),
        client: MockClient((_) async => http.Response('not-json', 502)),
      );

      try {
        await client.getJson('/health');
        fail('Expected WayangApiException');
      } on WayangApiException catch (error) {
        expect(error.status, 502);
        expect(error.code, 'HTTP_502');
        expect(error.message, 'Request failed (HTTP 502)');
        expect(error.wemError, isNull);
      }
    });
  });
}
