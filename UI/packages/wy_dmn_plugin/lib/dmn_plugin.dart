import 'package:material_ui/material_ui.dart';
import 'package:wy_plugin_core/wy_plugin_core.dart';

import 'screens/dmn_screen.dart';

Widget _buildDmnScreen(BuildContext _) => const DmnScreen();

class DmnPlugin extends StudioPlugin {
  const DmnPlugin();
  @override
  String get id => 'dmn';
  @override
  String get name => 'DMN Decision Tables';
  @override
  String get description =>
      'Decision tables: hit policies, server-side test and validation, publish.';
  @override
  IconData get icon => Icons.table_chart_rounded;
  @override
  StudioCapabilityManifest get capabilityManifest =>
      const StudioCapabilityManifest(
        id: 'dmn',
        version: '1.0.0',
        name: 'DMN Decision Tables',
        description: 'DMN decision-table authoring and validation.',
        contributions: [
          StudioCapabilityContribution(
            id: 'dmn.decision-editor',
            kind: StudioContributionKind.editor,
            version: '1.0.0',
            documentKind: 'wayang.decision/v1',
          ),
          StudioCapabilityContribution(
            id: 'dmn.decision-document',
            kind: StudioContributionKind.documentSchema,
            version: '1.0.0',
            documentKind: 'wayang.decision/v1',
          ),
        ],
        engineIds: ['wayang.dmn'],
        studioModes: {'process'},
      );
  @override
  PluginNavEntry get navEntry => PluginNavEntry(
        label: 'Decision Tables',
        icon: Icons.table_chart_rounded,
        builder: _buildDmnScreen,
      );
}
