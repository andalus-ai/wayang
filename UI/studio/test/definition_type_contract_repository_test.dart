import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:wy_plugin_core/plugins/capability_manifest.dart';
import 'package:wy_schema/wy_schema.dart';
import 'package:wy_network/api/api_client.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';

void main() {
  test('saveDraft refuses to write when Studio and server contracts disagree',
      () async {
    final requests = <http.Request>[];
    final client = MockClient((request) async {
      requests.add(request);
      return http.Response(
        jsonEncode([
          {
            'apiVersion': 'wayang.process/v1',
            'kind': 'Process',
            'legacyKind': 'PROCESS',
            'schema': {'type': 'object'},
            'studioEngineIds': ['wayang.integration'],
          },
        ]),
        200,
        headers: {'content-type': 'application/json'},
      );
    });
    const manifest = StudioCapabilityManifest(
      id: 'bpmn',
      version: '1.0.0',
      name: 'BPMN',
      description: 'Process authoring',
      contributions: [
        StudioCapabilityContribution(
          id: 'bpmn.editor',
          kind: StudioContributionKind.editor,
          version: '1.0.0',
          documentKind: 'wayang.process/v1',
        ),
      ],
      engineIds: ['wayang.bpmn'],
    );
    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'https://wayang.example'),
          client: client),
      capabilityManifests: const [manifest],
    );

    await expectLater(
      repository
          .saveDraft(DefinitionKind.process, 'orders', const {'id': 'orders'}),
      throwsA(
        isA<WayangApiException>()
            .having((error) => error.code, 'code', 'STUDIO_CONTRACT_MISMATCH')
            .having((error) => error.details, 'details', isNotEmpty),
      ),
    );

    expect(requests, hasLength(1));
    expect(requests.single.method, 'GET');
    expect(requests.single.url.path, '/api/v1/catalog/definition-types');
  });
  test(
      'publish refuses to publish when the server lacks the Studio engine contract',
      () async {
    final requests = <http.Request>[];
    final client = MockClient((request) async {
      requests.add(request);
      return http.Response(
        jsonEncode([
          {
            'apiVersion': 'wayang.process/v1',
            'kind': 'Process',
            'schema': {'type': 'object'},
            'studioEngineIds': [],
          },
        ]),
        200,
        headers: {'content-type': 'application/json'},
      );
    });
    const manifest = StudioCapabilityManifest(
      id: 'bpmn',
      version: '1.0.0',
      name: 'BPMN',
      description: 'Process authoring',
      contributions: [
        StudioCapabilityContribution(
          id: 'bpmn.editor',
          kind: StudioContributionKind.editor,
          version: '1.0.0',
          documentKind: 'wayang.process/v1',
        ),
      ],
      engineIds: ['wayang.bpmn'],
    );
    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'https://wayang.example'),
          client: client),
      capabilityManifests: const [manifest],
    );

    await expectLater(
      repository.publish(DefinitionKind.process, 'orders'),
      throwsA(isA<WayangApiException>()
          .having((error) => error.code, 'code', 'STUDIO_CONTRACT_MISMATCH')),
    );

    expect(requests, hasLength(1));
    expect(requests.single.method, 'GET');
    expect(requests.single.url.path, '/api/v1/catalog/definition-types');
  });
}
