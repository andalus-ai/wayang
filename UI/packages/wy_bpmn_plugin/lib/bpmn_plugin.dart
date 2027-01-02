import 'package:material_ui/material_ui.dart';
import 'package:wy_plugin_core/plugins/capability_manifest.dart';
import 'package:wy_plugin_core/plugins/plugin.dart';

import 'bpmn_screen.dart';

Widget _buildBpmnScreen(BuildContext _) => const BpmnScreen();

class BpmnPlugin extends StudioPlugin {
  const BpmnPlugin();
  @override
  String get id => 'bpmn';
  @override
  String get name => 'Process Designer';
  @override
  String get description =>
      'BPMN processes: design, validate, publish, import and export.';
  @override
  IconData get icon => Icons.account_tree_rounded;
  @override
  StudioCapabilityManifest get capabilityManifest =>
      const StudioCapabilityManifest(
        id: 'bpmn',
        version: '1.0.0',
        name: 'Process Designer',
        description: 'BPMN process authoring and validation.',
        contributions: [
          StudioCapabilityContribution(
            id: 'bpmn.process-editor',
            kind: StudioContributionKind.editor,
            version: '1.0.0',
            documentKind: 'wayang.process/v1',
          ),
          StudioCapabilityContribution(
            id: 'bpmn.process-document',
            kind: StudioContributionKind.documentSchema,
            version: '1.0.0',
            documentKind: 'wayang.process/v1',
          ),
        ],
        engineIds: ['wayang.bpmn'],
        studioModes: {'process'},
      );
  @override
  PluginNavEntry get navEntry => PluginNavEntry(
    label: 'Process Designer',
    icon: Icons.account_tree_rounded,
    builder: _buildBpmnScreen,
  );
}
