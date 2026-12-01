import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/plugins/bpmn_plugin.dart';
import 'package:wayang_studio/plugins/capability_manifest.dart';
import 'package:wayang_studio/plugins/definitions_plugins.dart';
import 'package:wayang_studio/plugins/dmn_plugin.dart';
import 'package:wayang_studio/plugins/registry.dart';

void main() {
  group('Studio capability manifests', () {
    test('built-in plugins expose unique manifests aligned with plugin IDs', () {
      const plugins = [BpmnPlugin(), DmnPlugin(), AgentsPlugin(), SkillsPlugin(), PipelinesPlugin()];
      expect(validateStudioPlugins(plugins), isEmpty);
      expect(allCapabilityManifests(plugins).map((m) => m.id), ['bpmn', 'dmn', 'agents', 'skills', 'pipelines']);
    });
    test('keeps authoring and runtime dependencies independently queryable', () {
      const manifest = StudioCapabilityManifest(
        id: 'example', version: '1.0.0', name: 'Example', description: 'Test', contributions: [],
        dependencies: [
          StudioCapabilityDependency(id: 'studio.forms', versionConstraint: '^1.0', scope: StudioDependencyScope.authoring),
          StudioCapabilityDependency(id: 'engine.example', versionConstraint: '2.1.0', scope: StudioDependencyScope.runtime),
        ],
      );
      expect(manifest.authoringDependencies.map((d) => d.id), ['studio.forms']);
      expect(manifest.runtimeDependencies.map((d) => d.id), ['engine.example']);
    });
    test('rejects duplicate capability and contribution IDs', () {
      const first = StudioCapabilityManifest(id: 'example', version: '1.0.0', name: 'Example', description: 'Test', contributions: [
        StudioCapabilityContribution(id: 'example.editor', kind: StudioContributionKind.editor, version: '1.0.0'),
        StudioCapabilityContribution(id: 'example.editor', kind: StudioContributionKind.inspector, version: '1.0.0'),
      ]);
      const duplicate = StudioCapabilityManifest(id: 'example', version: '1.0.0', name: 'Duplicate', description: 'Duplicate', contributions: []);
      final errors = validateStudioCapabilityManifests([first, duplicate]);
      expect(errors, hasLength(2));
      expect(errors.join(' '), contains('Duplicate Studio capability ID'));
      expect(errors.join(' '), contains('duplicate contribution'));
    });
    test('rejects incomplete dependency declarations', () {
      const manifest = StudioCapabilityManifest(id: 'example', version: '1.0.0', name: 'Example', description: 'Test', contributions: [
      ], dependencies: [StudioCapabilityDependency(id: '', versionConstraint: '', scope: StudioDependencyScope.runtime)]);
      expect(validateStudioCapabilityManifests([manifest]), hasLength(1));
    });
  });
}
