import 'package:material_ui/material_ui.dart';
import 'package:wy_plugin_core/plugins/capability_manifest.dart';
import 'package:wy_plugin_core/plugins/plugin.dart';

class AgentsPlugin extends StudioPlugin {
  const AgentsPlugin({this.screenBuilder});
  final WidgetBuilder? screenBuilder;
  @override
  String get id => 'agents';
  @override
  String get name => 'Agents';
  @override
  String get description =>
      'Agent definitions (model, instructions, tools) executed by Andalus.';
  @override
  IconData get icon => Icons.smart_toy_outlined;
  @override
  StudioCapabilityManifest
  get capabilityManifest => const StudioCapabilityManifest(
    id: 'agents',
    version: '1.0.0',
    name: 'Agents',
    description:
        'Agent definition authoring backed by the Andalus execution adapter.',
    contributions: [
      StudioCapabilityContribution(
        id: 'agents.definition-editor',
        kind: StudioContributionKind.editor,
        version: '1.0.0',
        documentKind: 'wayang.agent/v1',
      ),
    ],
    engineIds: ['andalus.agent'],
    studioModes: {'agent', 'process'},
  );
  @override
  PluginNavEntry get navEntry => PluginNavEntry(
    label: 'Agents',
    icon: Icons.smart_toy_outlined,
    builder: screenBuilder ?? (context) => const SizedBox.shrink(),
  );
}

class PipelinesPlugin extends StudioPlugin {
  const PipelinesPlugin({this.screenBuilder});
  final WidgetBuilder? screenBuilder;
  @override
  String get id => 'pipelines';
  @override
  String get name => 'Pipelines';
  @override
  String get description =>
      'Enterprise-integration pipelines run by EIP tasks.';
  @override
  IconData get icon => Icons.hub_outlined;
  @override
  StudioCapabilityManifest get capabilityManifest =>
      const StudioCapabilityManifest(
        id: 'pipelines',
        version: '1.0.0',
        name: 'Pipelines',
        description: 'Enterprise integration pipeline authoring.',
        contributions: [
          StudioCapabilityContribution(
            id: 'integration.pipeline-editor',
            kind: StudioContributionKind.editor,
            version: '1.0.0',
            documentKind: 'wayang.integration.pipeline/v1',
          ),
        ],
        engineIds: ['wayang.integration'],
        studioModes: {'integration'},
      );
  @override
  PluginNavEntry get navEntry => PluginNavEntry(
    label: 'Pipelines',
    icon: Icons.hub_outlined,
    builder: screenBuilder ?? (context) => const SizedBox.shrink(),
  );
}
