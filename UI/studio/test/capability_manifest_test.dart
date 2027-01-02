import 'package:flutter_test/flutter_test.dart';
import 'package:wy_agent_plugin/agent/agents_plugins.dart';
import 'package:wy_agent_plugin/skills/skills_plugin.dart';
import 'package:wy_bpmn_plugin/bpmn_plugin.dart';
import 'package:wy_dmn_plugin/dmn_plugin.dart';
import 'package:wy_plugin_core/wy_plugin_core.dart';
import 'package:wayang_studio/registry.dart';
import 'package:wy_studio_core/studio/studio_modes.dart';

void main() {
  group('Studio capability manifests', () {
    test('built-in plugins expose unique manifests aligned with plugin IDs',
        () {
      const plugins = [
        BpmnPlugin(),
        DmnPlugin(),
        AgentsPlugin(),
        SkillsPlugin(),
        PipelinesPlugin()
      ];
      expect(validateStudioPlugins(plugins), isEmpty);
      expect(allCapabilityManifests(plugins).map((m) => m.id),
          ['bpmn', 'dmn', 'agents', 'skills', 'pipelines']);
    });

    test('built-in capabilities declare their intended Studio modes', () {
      const plugins = [
        BpmnPlugin(),
        DmnPlugin(),
        AgentsPlugin(),
        SkillsPlugin(),
        PipelinesPlugin()
      ];
      final manifests = allCapabilityManifests(plugins);
      final byId = {for (final manifest in manifests) manifest.id: manifest};
      expect(byId['bpmn']!.studioModes, {'process'});
      expect(byId['dmn']!.studioModes, {'process'});
      expect(byId['agents']!.studioModes, {'agent', 'process'});
      expect(byId['skills']!.studioModes, {'agent'});
      expect(byId['pipelines']!.studioModes, {'integration'});
    });

    test(
        'mode registry projects capability packs without changing runtime permissions',
        () {
      const plugins = [
        BpmnPlugin(),
        DmnPlugin(),
        AgentsPlugin(),
        SkillsPlugin(),
        PipelinesPlugin()
      ];
      final registry = StudioModeRegistry.fromPlugins(
        plugins,
        modes: [
          for (final mode in StudioMode.values)
            StudioModeDefinition(
              id: mode.name,
              label: mode.label,
              tagline: mode.tagline,
              description: mode.description,
            ),
        ],
      );
      expect(registry.capabilitiesFor('all'),
          {'bpmn', 'dmn', 'agents', 'skills', 'pipelines'});
      expect(registry.capabilitiesFor('agent'), {'agents', 'skills'});
      expect(registry.capabilitiesFor('process'), {'bpmn', 'dmn', 'agents'});
      expect(registry.capabilitiesFor('integration'), {'pipelines'});
      expect(registry.require('agent').label, StudioMode.agent.label);
      expect(() => registry.require('future-mode'), throwsArgumentError);
    });

    test(
        'built-in contribution document kinds and engines match server contracts',
        () {
      const plugins = [
        BpmnPlugin(),
        DmnPlugin(),
        AgentsPlugin(),
        SkillsPlugin(),
        PipelinesPlugin()
      ];
      final byId = {
        for (final manifest in allCapabilityManifests(plugins))
          manifest.id: manifest
      };
      final expected = {
        'bpmn': ('wayang.process/v1', ['wayang.bpmn']),
        'dmn': ('wayang.decision/v1', ['wayang.dmn']),
        'agents': ('wayang.agent/v1', ['andalus.agent']),
        'skills': ('wayang.skill/v1', <String>[]),
        'pipelines': ('wayang.integration.pipeline/v1', ['wayang.integration']),
      };
      for (final entry in expected.entries) {
        final manifest = byId[entry.key]!;
        expect(
            manifest.contributions
                .where((c) => c.documentKind != null)
                .map((c) => c.documentKind)
                .toSet(),
            {entry.value.$1});
        expect(manifest.engineIds, entry.value.$2);
      }
    });

    test('unknown mode references fail manifest validation', () {
      const manifest = StudioCapabilityManifest(
        id: 'example',
        version: '1.0.0',
        name: 'Example',
        description: 'Test',
        contributions: [],
        studioModes: {'agent', 'creative'},
      );
      expect(validateStudioCapabilityManifests([manifest]), hasLength(1));
      expect(validateStudioCapabilityManifests([manifest]).single,
          contains('unknown Studio mode "creative"'));
    });

    test('keeps authoring and runtime dependencies independently queryable',
        () {
      const manifest = StudioCapabilityManifest(
        id: 'example',
        version: '1.0.0',
        name: 'Example',
        description: 'Test',
        contributions: [],
        dependencies: [
          StudioCapabilityDependency(
              id: 'studio.forms',
              versionConstraint: '^1.0',
              scope: StudioDependencyScope.authoring),
          StudioCapabilityDependency(
              id: 'engine.example',
              versionConstraint: '2.1.0',
              scope: StudioDependencyScope.runtime),
        ],
      );
      expect(manifest.authoringDependencies.map((d) => d.id), ['studio.forms']);
      expect(manifest.runtimeDependencies.map((d) => d.id), ['engine.example']);
    });
    test('rejects duplicate capability and contribution IDs', () {
      const first = StudioCapabilityManifest(
          id: 'example',
          version: '1.0.0',
          name: 'Example',
          description: 'Test',
          contributions: [
            StudioCapabilityContribution(
                id: 'example.editor',
                kind: StudioContributionKind.editor,
                version: '1.0.0'),
            StudioCapabilityContribution(
                id: 'example.editor',
                kind: StudioContributionKind.inspector,
                version: '1.0.0'),
          ]);
      const duplicate = StudioCapabilityManifest(
          id: 'example',
          version: '1.0.0',
          name: 'Duplicate',
          description: 'Duplicate',
          contributions: []);
      final errors = validateStudioCapabilityManifests([first, duplicate]);
      expect(errors, hasLength(2));
      expect(errors.join(' '), contains('Duplicate Studio capability ID'));
      expect(errors.join(' '), contains('duplicate contribution'));
    });
    test('rejects incomplete dependency declarations', () {
      const manifest = StudioCapabilityManifest(
          id: 'example',
          version: '1.0.0',
          name: 'Example',
          description: 'Test',
          contributions: [],
          dependencies: [
            StudioCapabilityDependency(
                id: '',
                versionConstraint: '',
                scope: StudioDependencyScope.runtime)
          ]);
      expect(validateStudioCapabilityManifests([manifest]), hasLength(1));
    });
  });
}
