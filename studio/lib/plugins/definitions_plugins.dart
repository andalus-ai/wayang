import 'package:flutter/material.dart';
import '../features/definitions/definitions_screen.dart';
import '../models/wayang.dart';
import 'capability_manifest.dart';
import 'plugin.dart';

class AgentsPlugin extends StudioPlugin {
  const AgentsPlugin();
  @override String get id => 'agents';
  @override String get name => 'Agents';
  @override String get description => 'Agent definitions (model, instructions, tools) executed by Andalus.';
  @override IconData get icon => Icons.smart_toy_outlined;
  @override
  StudioCapabilityManifest get capabilityManifest => const StudioCapabilityManifest(
    id: 'agents', version: '1.0.0', name: 'Agents',
    description: 'Agent definition authoring backed by the Andalus execution adapter.',
    contributions: [StudioCapabilityContribution(id: 'agents.definition-editor', kind: StudioContributionKind.editor, version: '1.0.0', documentKind: 'wayang.agent/v1')],
    engineIds: ['andalus.agent'],
    studioModes: {'agent', 'process'},
  );
  @override PluginNavEntry get navEntry => PluginNavEntry(label: 'Agents', icon: Icons.smart_toy_outlined, builder: (context) => const DefinitionsScreen(kind: DefinitionKind.agent));
}

class SkillsPlugin extends StudioPlugin {
  const SkillsPlugin();
  @override String get id => 'skills';
  @override String get name => 'Skills';
  @override String get description => 'Reusable know-how an agent lists by id: instructions plus optional tools.';
  @override IconData get icon => Icons.menu_book_outlined;
  @override
  StudioCapabilityManifest get capabilityManifest => const StudioCapabilityManifest(
    id: 'skills', version: '1.0.0', name: 'Skills', description: 'Reusable agent skill authoring.',
    contributions: [StudioCapabilityContribution(id: 'skills.definition-editor', kind: StudioContributionKind.editor, version: '1.0.0', documentKind: 'wayang.skill/v1')],
    studioModes: {'agent'},
  );
  @override PluginNavEntry get navEntry => PluginNavEntry(label: 'Skills', icon: Icons.menu_book_outlined, builder: (context) => const DefinitionsScreen(kind: DefinitionKind.skill));
}

class PipelinesPlugin extends StudioPlugin {
  const PipelinesPlugin();
  @override String get id => 'pipelines';
  @override String get name => 'Pipelines';
  @override String get description => 'Enterprise-integration pipelines run by EIP tasks.';
  @override IconData get icon => Icons.hub_outlined;
  @override
  StudioCapabilityManifest get capabilityManifest => const StudioCapabilityManifest(
    id: 'pipelines', version: '1.0.0', name: 'Pipelines', description: 'Enterprise integration pipeline authoring.',
    contributions: [StudioCapabilityContribution(id: 'integration.pipeline-editor', kind: StudioContributionKind.editor, version: '1.0.0', documentKind: 'wayang.pipeline/v1')],
    engineIds: ['wayang.integration'],
    studioModes: {'integration'},
  );
  @override PluginNavEntry get navEntry => PluginNavEntry(label: 'Pipelines', icon: Icons.hub_outlined, builder: (context) => const DefinitionsScreen(kind: DefinitionKind.pipeline));
}
