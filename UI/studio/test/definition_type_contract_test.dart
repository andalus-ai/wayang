import 'package:flutter_test/flutter_test.dart';
import 'package:wy_plugin_core/plugins/capability_manifest.dart';
import 'package:wy_schema/definitions/definition_type_contract.dart';

void main() {
  group('Definition type contract validation', () {
    const bpmn = StudioCapabilityManifest(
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

    test('accepts a Studio contribution matching the trusted server catalog',
        () {
      final errors = validateDefinitionTypeContracts(
        manifests: [bpmn],
        serverTypes: [
          DefinitionTypeContract(
            apiVersion: 'wayang.process/v1',
            kind: 'Process',
            legacyKind: 'PROCESS',
            schema: const {'type': 'object'},
            studioEngineIds: const ['wayang.bpmn'],
          ),
        ],
      );

      expect(errors, isEmpty);
    });

    test('rejects unknown document types without inferring aliases', () {
      final errors = validateDefinitionTypeContracts(
        manifests: [
          const StudioCapabilityManifest(
            id: 'pipelines',
            version: '1.0.0',
            name: 'Pipelines',
            description: 'Integration pipelines',
            contributions: [
              StudioCapabilityContribution(
                id: 'pipeline.editor',
                kind: StudioContributionKind.editor,
                version: '1.0.0',
                documentKind: 'wayang.pipeline/v1',
              ),
            ],
            engineIds: ['wayang.integration'],
          ),
        ],
        serverTypes: const [],
      );

      expect(errors, hasLength(1));
      expect(errors.single,
          contains('unsupported document type "wayang.pipeline/v1"'));
    });

    test('rejects engine declarations that differ from server ownership', () {
      final errors = validateDefinitionTypeContracts(
        manifests: [bpmn],
        serverTypes: [
          DefinitionTypeContract(
            apiVersion: 'wayang.process/v1',
            kind: 'Process',
            schema: const {'type': 'object'},
            studioEngineIds: const ['wayang.integration'],
          ),
        ],
      );

      expect(errors, hasLength(1));
      expect(errors.single, contains('engine IDs'));
      expect(errors.single, contains('wayang.bpmn'));
      expect(errors.single, contains('wayang.integration'));
    });

    test('reports duplicate apiVersion entries in a malformed catalog', () {
      final descriptor = DefinitionTypeContract(
        apiVersion: 'wayang.process/v1',
        kind: 'Process',
        schema: const {'type': 'object'},
        studioEngineIds: const ['wayang.bpmn'],
      );
      final errors = validateDefinitionTypeContracts(
        manifests: [bpmn],
        serverTypes: [descriptor, descriptor],
      );

      expect(errors, hasLength(1));
      expect(errors.single, contains('duplicate apiVersion'));
    });

    test('rejects a descriptor missing Studio engine ownership metadata', () {
      expect(
        () => DefinitionTypeContract.fromJson({
          'apiVersion': 'wayang.process/v1',
          'kind': 'Process',
          'schema': {'type': 'object'},
        }),
        throwsFormatException,
      );
    });

    test('parses trusted descriptor JSON', () {
      final descriptor = DefinitionTypeContract.fromJson({
        'apiVersion': 'wayang.process/v1',
        'kind': 'Process',
        'legacyKind': 'PROCESS',
        'schema': {'type': 'object'},
        'studioEngineIds': ['wayang.bpmn'],
      });

      expect(descriptor.apiVersion, 'wayang.process/v1');
      expect(descriptor.legacyKind, 'PROCESS');
      expect(descriptor.studioEngineIds, ['wayang.bpmn']);
      expect(descriptor.schema, {'type': 'object'});
    });
  });
}
