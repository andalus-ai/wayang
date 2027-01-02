import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_plugin_core/wy_plugin_core.dart';
import 'package:wy_studio_core/studio/studio_modes.dart';

import 'package:wayang_studio/features/shell/studio_navigation.dart';

Widget _customScreen(BuildContext context) => const SizedBox.shrink();

class _CustomPlugin extends StudioPlugin {
  const _CustomPlugin();

  @override
  String get id => 'custom';

  @override
  String get name => 'Custom';

  @override
  String get description => 'Test capability';

  @override
  IconData get icon => Icons.extension;

  @override
  StudioCapabilityManifest get capabilityManifest =>
      const StudioCapabilityManifest(
        id: 'custom',
        version: '1.0.0',
        name: 'Custom',
        description: 'Test capability',
        contributions: [],
        studioModes: {'agent'},
      );

  @override
  PluginNavEntry get navEntry => PluginNavEntry(
        label: 'Custom',
        icon: Icons.extension,
        builder: _customScreen,
        group: 'Build',
        order: -1,
      );
}

void main() {
  group('buildStudioNavigationItems', () {
    test('includes fixed platform sections in deterministic order', () {
      final items = buildStudioNavigationItems(
        StudioPluginCatalog.fromPlugins(const []),
        StudioMode.all,
      );

      expect(items.first.key, 'dashboard');
      expect(
        items.map((item) => item.key),
        containsAll([
          'components',
          'runs',
          'tasks',
          'projects',
          'channels',
          'mapper',
          'mcp',
          'secrets',
          'config',
          'release',
          'workspace',
          'surfaces',
          'feedback',
          'settings',
        ]),
      );
      expect(items.map((item) => item.key).toSet().length, items.length);
    });

    test('preserves plugin-owned builder and navigation metadata', () {
      final items = buildStudioNavigationItems(
        StudioPluginCatalog.fromPlugins(const [_CustomPlugin()]),
        StudioMode.agent,
      );
      final custom = items.singleWhere((item) => item.key == 'custom');

      expect(custom.label, 'Custom');
      expect(custom.group, 'Build');
      expect(custom.order, -1);
      expect(custom.builder, same(_customScreen));
    });
  });
}
