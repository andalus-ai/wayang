import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:wayang_studio/features/api/api_client.dart';
import 'package:wayang_studio/features/studio/wayang_repository.dart';
import 'package:wayang_studio/features/release/models/release_form.dart';

void main() {
  test('planRelease preserves structured publisher validation errors', () async {
    late http.Request captured;
    final api = ApiClient(
      const ApiConfig(baseUrl: 'https://wayang.example.test'),
      client: MockClient((request) async {
        captured = request;
        return http.Response(
          jsonEncode({
            'type': 'about:blank',
            'title': 'Release preview cannot be generated',
            'status': 422,
            'code': 'WYG-PUBL-001',
            'category': 'VALIDATION',
            'severity': 'WARNING',
            'retryable': false,
            'messageKey': 'errors.release.preview.invalid',
            'traceId': 'trace-release-preview',
            'correlationId': 'corr-release-preview',
            'fieldErrors': [
              {
                'field': 'definitions[0].version',
                'code': 'WYG-VALD-002',
                'messageKey': 'errors.release.definition.version',
              },
            ],
          }),
          422,
          headers: {'content-type': 'application/problem+json'},
        );
      }),
    );
    final repository = WayangRepository(api);
    const form = ReleaseForm(
      target: 'SERVICE',
      groupId: 'com.example',
      artifactId: 'orders',
      version: '1.2.3',
      port: 8080,
      profile: 'full',
    );

    await expectLater(
      repository.planRelease('project-123', form),
      throwsA(
        isA<WayangApiException>()
            .having((error) => error.status, 'HTTP status', 422)
            .having((error) => error.code, 'WEM code', 'WYG-PUBL-001')
            .having((error) => error.traceId, 'trace ID',
                'trace-release-preview')
            .having((error) => error.correlationId, 'correlation ID',
                'corr-release-preview')
            .having((error) => error.fieldErrors, 'field errors', hasLength(1))
            .having((error) => error.fieldErrors.single.field, 'field name',
                'definitions[0].version')
            .having((error) => error.retryable, 'retryability', isFalse),
      ),
    );

    expect(captured.method, 'POST');
    expect(captured.url.path,
        '/api/v1/projects/project-123/release/plan');
    expect(jsonDecode(captured.body), form.toJson());
  });
}
