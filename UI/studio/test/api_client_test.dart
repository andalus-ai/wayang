import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:wayang_studio/features/api/api_client.dart';

void main() {
  group('ApiClient.postBytes', () {
    test('sends authenticated JSON and preserves archive bytes and headers',
        () async {
      late http.Request captured;
      final client = MockClient((request) async {
        captured = request;
        return http.Response.bytes(
          [0x50, 0x4b, 0x03, 0x04, 0x01],
          200,
          headers: {
            'content-type': 'application/zip',
            'X-Wayang-Release-Sha256': 'abc123',
            'X-Wayang-Release-Signature-Ed25519': 'signature',
            'X-Wayang-Release-Key-Id': 'key-01',
          },
        );
      });
      final api = ApiClient(
        const ApiConfig(
          baseUrl: 'https://wayang.example.test',
          token: 'test-token',
          tenant: 'tenant-a',
        ),
        client: client,
      );

      final result = await api.postBytes(
        '/api/v1/projects/p1/release',
        body: {'target': 'SERVICE', 'version': '1.2.3'},
      );

      expect(captured.method, 'POST');
      expect(captured.url.path, '/api/v1/projects/p1/release');
      expect(captured.headers['authorization'], 'Bearer test-token');
      expect(captured.headers['x-tenant'], 'tenant-a');
      expect(jsonDecode(captured.body), {
        'target': 'SERVICE',
        'version': '1.2.3',
      });
      expect(captured.headers['accept'], contains('application/zip'));
      expect(result.bytes, [0x50, 0x4b, 0x03, 0x04, 0x01]);
      expect(result.header('X-Wayang-Release-Sha256'), 'abc123');
      expect(result.header('x-wayang-release-signature-ed25519'), 'signature');
      expect(result.header('x-wayang-release-key-id'), 'key-01');
    });

    test('decodes publisher errors instead of treating them as ZIP data',
        () async {
      final api = ApiClient(
        const ApiConfig(baseUrl: 'https://wayang.example.test'),
        client: MockClient((_) async => http.Response(
              jsonEncode({
                'code': 'RELEASE_NOT_READY',
                'message': 'A referenced definition is not published.',
                'details': ['Publish process:orders first.'],
              }),
              409,
              headers: {'content-type': 'application/json'},
            )),
      );

      await expectLater(
        api.postBytes('/api/v1/projects/p1/release', body: const {}),
        throwsA(
          isA<WayangApiException>()
              .having((e) => e.status, 'status', 409)
              .having((e) => e.code, 'code', 'RELEASE_NOT_READY')
              .having((e) => e.details, 'details',
                  ['Publish process:orders first.']),
        ),
      );
    });
  });
}
