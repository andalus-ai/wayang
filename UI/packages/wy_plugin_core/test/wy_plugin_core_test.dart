import 'package:flutter/widgets.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_plugin_core/wy_plugin_core.dart';

class _TestPlugin extends StudioPlugin {
  const _TestPlugin({
    required this.pluginId,
    required this.modes,
    this.withNavigation = true,
    this.tabs = const [],
  });

  final String pluginId;
  final Set<String> modes;
  final bool withNavigation;
  final List<StudioDockTab> tabs;

  @override
  String get id => pluginId;
  @override
  String get name => pluginId;
  @override
  String get description => 'Test plugin';
  @override
  IconData get icon => Icons.extension;
  @override
  StudioCapabilityManifest get capabilityManifest =>
      StudioCapabilityManifest(
        id: pluginId,
        version: '1.0.0',
        name: pluginId,
        description: 'Test capability',
        contributions: const [],
        studioModes: modes,
      );
  @override
  PluginNavEntry? get navEntry => withNavigation
      ? PluginNavEntry(
          label: pluginId,
          icon: Icons.extension,
          builder: (_) => const SizedBox(),
        )
      : null;
  @override
  List<StudioDockTab> get dockTabs => tabs;
}

void main() {
  test('public barrel exposes and validates capability contracts', () {
    const manifest = StudioCapabilityManifest(
      id: 'sample',
      version: '1.0.0',
      name: 'Sample capability',
      description: 'A test capability',
      contributions: [
        StudioCapabilityContribution(
          id: 'sample.editor',
          kind: StudioContributionKind.editor,
          version: '1.0.0',
        ),
      ],
      studioModes: {'agent'},
    );

    expect(validateStudioCapabilityManifests([manifest]), isEmpty);
    expect(
      validateStudioCapabilityManifests([manifest, manifest]),
      contains('Duplicate Studio capability ID "sample".'),
    );
  });

  test('catalog validates plugin identity and projects navigation by mode', () {
    const plugins = [
      _TestPlugin(pluginId: 'agents', modes: {'agent', 'process'}),
      _TestPlugin(pluginId: 'bpmn', modes: {'process'}),
      _TestPlugin(pluginId: 'shared', modes: {}),
      _TestPlugin(
        pluginId: 'headless',
        modes: {'agent'},
        withNavigation: false,
      ),
    ];

    final catalog = StudioPluginCatalog.fromPlugins(plugins);

    expect(
      catalog.navigationEntriesForMode('agent').map((entry) => entry.key),
      ['agents', 'shared'],
    );
    expect(
      catalog.navigationEntriesForMode('process').map((entry) => entry.key),
      ['agents', 'bpmn', 'shared'],
    );
    expect(catalog.capabilityManifests, hasLength(4));
    expect(
      catalog.navigationEntriesForMode('all').map((entry) => entry.key),
      ['agents', 'bpmn', 'shared'],
    );
  });

  test('mode registry uses host-supplied mode definitions', () {
    const plugins = [
      _TestPlugin(pluginId: 'agents', modes: {'agent', 'process'}),
      _TestPlugin(pluginId: 'bpmn', modes: {'process'}),
      _TestPlugin(pluginId: 'shared', modes: {}),
    ];
    final registry = StudioModeRegistry.fromPlugins(
      plugins,
      modes: const [
        StudioModeDefinition(
          id: 'all',
          label: 'Everything',
          tagline: 'All capabilities',
          description: 'All registered capabilities',
        ),
        StudioModeDefinition(
          id: 'agent',
          label: 'Agent builder',
          tagline: 'Agents',
          description: 'Agent authoring',
        ),
      ],
    );

    expect(registry.capabilitiesFor('all'), {'agents', 'bpmn', 'shared'});
    expect(registry.capabilitiesFor('agent'), {'agents', 'shared'});
  });

  test('catalog rejects duplicate plugin and dock tab IDs', () {
    const tab = StudioDockTab(
      id: 'inspector',
      label: 'Inspector',
      icon: Icons.tune,
      builder: _emptyWidget,
    );
    const first = _TestPlugin(
      pluginId: 'sample',
      modes: {},
      tabs: [tab],
    );
    const duplicatePlugin = _TestPlugin(pluginId: 'sample', modes: {});
    const duplicateTab = _TestPlugin(
      pluginId: 'other',
      modes: {},
      tabs: [tab],
    );

    expect(
      () => StudioPluginCatalog.fromPlugins([first, duplicatePlugin]),
      throwsArgumentError,
    );
    expect(
      () => StudioPluginCatalog.fromPlugins([first, duplicateTab]),
      throwsArgumentError,
    );
  });
}

Widget _emptyWidget(BuildContext context) => const SizedBox();
