import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:wy_network/api/api_client.dart';
import 'package:wy_agent_core/model/model_catalog_client.dart';

void main() {
  group('ModelCatalogClient', () {
    test(
        'parses exact composite identity, optional metadata and discovery state',
        () async {
      final client = ModelCatalogClient(ApiClient(
        const ApiConfig(baseUrl: 'https://andalus.example', token: 'token-1'),
        client: MockClient((request) async {
          expect(request.url.path, '/api/v1/models');
          expect(request.url.queryParameters, {
            'providerId': 'provider-a',
            'capability': 'tool-calling',
            'offset': '0',
            'limit': '50',
          });
          expect(request.headers['authorization'], 'Bearer token-1');
          return http.Response(jsonEncode(_page()), 200);
        }),
      ));

      final page = await client.list(
        providerId: 'provider-a',
        capability: 'tool-calling',
        limit: 50,
      );

      expect(page.catalogGeneration, 12);
      expect(page.totalCount, 2);
      expect(page.hasMore, isTrue);
      expect(page.discovery.status, 'DEGRADED');
      expect(page.discovery.degradedSourceCount, 1);
      expect(page.models.single.providerId, 'provider-a');
      expect(page.models.single.modelId, 'shared/model-v2');
      expect(page.models.single.displayName, 'Friendly model');
      expect(
          page.models.single.capabilities, ['text-generation', 'tool-calling']);
      expect(page.models.single.limits?.contextTokens, 128000);
      expect(page.models.single.streamingSupported, isTrue);
      expect(page.models.single.structuredOutputSupported, isNull);
      expect(page.models.single.provenance?.source, 'VERIFIED_REGISTRY');
    });

    test('keeps same model id under different providers distinct', () async {
      final payload = _page()
        ..['totalCount'] = 2
        ..['models'] = [
          _model(provider: 'provider-a', model: 'shared-id'),
          _model(provider: 'provider-b', model: 'shared-id'),
        ];
      final client = ModelCatalogClient(ApiClient(
        const ApiConfig(baseUrl: 'https://andalus.example'),
        client:
            MockClient((_) async => http.Response(jsonEncode(payload), 200)),
      ));

      final page = await client.list();

      expect(page.models.map((model) => model.providerId).toList(),
          ['provider-a', 'provider-b']);
      expect(page.models.map((model) => model.modelId).toSet(), {'shared-id'});
    });

    test('preserves unknown future discovery states', () async {
      final payload = _page()
        ..['discovery'] = {
          'status': 'PARTIALLY_STALE',
          'sourceCount': 1,
          'healthySourceCount': 0,
          'degradedSourceCount': 1,
          'failedSourceCount': 0,
          'lastAttemptAt': null,
        };
      final client = ModelCatalogClient(ApiClient(
        const ApiConfig(baseUrl: 'https://andalus.example'),
        client:
            MockClient((_) async => http.Response(jsonEncode(payload), 200)),
      ));

      final page = await client.list();

      expect(page.discovery.status, 'PARTIALLY_STALE');
      expect(page.discovery.isDegraded, isFalse);
    });

    test('rejects malformed model identity instead of silently dropping it',
        () async {
      final payload = _page()
        ..['models'] = [
          {'providerId': 'provider-a', 'capabilities': []},
        ];
      final client = ModelCatalogClient(ApiClient(
        const ApiConfig(baseUrl: 'https://andalus.example'),
        client:
            MockClient((_) async => http.Response(jsonEncode(payload), 200)),
      ));

      await expectLater(client.list(), throwsFormatException);
    });

    test('validates pagination before making a request', () async {
      final client = ModelCatalogClient(ApiClient(
        const ApiConfig(baseUrl: 'https://andalus.example'),
        client: MockClient((_) async => fail('request should not be sent')),
      ));

      await expectLater(client.list(offset: -1), throwsArgumentError);
      await expectLater(client.list(limit: 201), throwsArgumentError);
    });

    test('maps server authorization errors through the shared API client',
        () async {
      final client = ModelCatalogClient(ApiClient(
        const ApiConfig(baseUrl: 'https://andalus.example'),
        client: MockClient((_) async => http.Response(
              jsonEncode(
                  {'code': 'FORBIDDEN', 'message': 'Catalog access denied'}),
              403,
            )),
      ));

      await expectLater(
        client.list(),
        throwsA(isA<WayangApiException>()
            .having((error) => error.isForbidden, 'isForbidden', isTrue)),
      );
    });
  });
}

Map<String, dynamic> _page() => {
      'catalogGeneration': 12,
      'capturedAt': '2026-12-11T02:00:00Z',
      'totalCount': 2,
      'offset': 0,
      'limit': 1,
      'discovery': {
        'status': 'DEGRADED',
        'sourceCount': 2,
        'healthySourceCount': 1,
        'degradedSourceCount': 1,
        'failedSourceCount': 0,
        'lastAttemptAt': '2026-12-11T01:59:00Z',
      },
      'models': [_model()],
    };

Map<String, dynamic> _model({
  String provider = 'provider-a',
  String model = 'shared/model-v2',
}) =>
    {
      'providerId': provider,
      'modelId': model,
      'displayName': 'Friendly model',
      'revision': 'revision-7',
      'capabilities': ['text-generation', 'tool-calling'],
      'limits': {'contextTokens': 128000, 'outputTokens': 8000},
      'deploymentLocation': 'REMOTE',
      'streamingSupported': true,
      'structuredOutputSupported': null,
      'provenance': {
        'source': 'VERIFIED_REGISTRY',
        'observedAt': '2026-12-11T01:58:00Z',
        'expiresAt': null,
      },
    };
