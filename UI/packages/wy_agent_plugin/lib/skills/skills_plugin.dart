import 'package:material_ui/material_ui.dart';
import 'package:wy_plugin_core/plugins/capability_manifest.dart';
import 'package:wy_plugin_core/plugins/plugin.dart';

class SkillsPlugin extends StudioPlugin {
  const SkillsPlugin({this.screenBuilder});
  final WidgetBuilder? screenBuilder;
  @override
  String get id => 'skills';
  @override
  String get name => 'Skills';
  @override
  String get description =>
      'Reusable know-how an agent lists by id: instructions plus optional tools.';
  @override
  IconData get icon => Icons.menu_book_outlined;
  @override
  StudioCapabilityManifest get capabilityManifest =>
      const StudioCapabilityManifest(
        id: 'skills',
        version: '1.0.0',
        name: 'Skills',
        description: 'Reusable agent skill authoring.',
        contributions: [
          StudioCapabilityContribution(
            id: 'skills.definition-editor',
            kind: StudioContributionKind.editor,
            version: '1.0.0',
            documentKind: 'wayang.skill/v1',
          ),
        ],
        studioModes: {'agent'},
      );
  @override
  PluginNavEntry get navEntry => PluginNavEntry(
    label: 'Skills',
    icon: Icons.menu_book_outlined,
    builder: screenBuilder ?? (context) => const SizedBox.shrink(),
  );
}
