import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:wayang_studio/registry.dart';
import 'package:wayang_studio/features/studio/studio_modes.dart';

void main() {
  test('catalog navigation keys and builders remain stable across mode changes',
      () {
    final container = ProviderContainer();
    addTearDown(container.dispose);

    final catalog = container.read(studioPluginCatalogProvider);
    final pluginsById = {
      for (final plugin in catalog.plugins)
        if (plugin.navEntry != null) plugin.id: plugin,
    };
    final snapshots = <String, Map<String, String>>{};

    for (final mode in StudioMode.values) {
      final entries = catalog.navigationEntriesForMode(mode.name);
      final keys = entries.map((entry) => entry.value.key).toList();

      expect(keys.toSet(), hasLength(keys.length),
          reason: 'Duplicate navigation keys in ${mode.name} mode');

      for (final entry in entries) {
        final plugin = pluginsById[entry.key];
        expect(plugin, isNotNull,
            reason: 'Unknown plugin contribution ${entry.key}');
        expect(entry.value.key, isNotEmpty);
        expect(entry.value.builder, same(plugin!.navEntry!.builder),
            reason: 'Builder identity changed for ${entry.value.key}');
      }

      snapshots[mode.name] = {
        for (final entry in entries) entry.key: entry.value.key,
      };
    }

    // Revisit every mode after traversing the full mode list. This catches
    // accidental mutable filtering/projection that leaks between modes.
    for (final mode in StudioMode.values) {
      final entries = catalog.navigationEntriesForMode(mode.name);
      expect(
        {for (final entry in entries) entry.key: entry.value.key},
        snapshots[mode.name],
        reason: 'Navigation projection drifted when returning to ${mode.name}',
      );
      for (final entry in entries) {
        final plugin = pluginsById[entry.key]!;
        expect(entry.value.builder, same(plugin.navEntry!.builder));
      }
    }
  });
}
