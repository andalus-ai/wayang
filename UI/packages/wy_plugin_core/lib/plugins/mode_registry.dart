import 'package:wy_plugin_core/mode_descriptor.dart';

import 'capability_manifest.dart';
import 'plugin.dart';

/// Projects a validated plugin inventory into mode-specific capability sets.
///
/// Mode definitions are supplied by the host so this package remains neutral
/// and does not depend on Studio's product-specific mode enum.
class StudioModeRegistry {
  StudioModeRegistry._(this._descriptors);

  final Map<String, StudioModeDescriptor> _descriptors;

  factory StudioModeRegistry.fromPlugins(
    List<StudioPlugin> plugins, {
    required Iterable<StudioModeDefinition> modes,
  }) {
    final catalog = StudioPluginCatalog.fromPlugins(plugins);
    final descriptors = <String, StudioModeDescriptor>{};

    for (final mode in modes) {
      if (mode.id.trim().isEmpty || descriptors.containsKey(mode.id)) {
        throw ArgumentError('Duplicate or empty Studio mode ID "${mode.id}".');
      }
      final capabilityIds = mode.id == 'all'
          ? catalog.capabilityManifests.map((manifest) => manifest.id).toSet()
          : catalog.capabilityManifests
              .where(
                (manifest) =>
                    manifest.studioModes.isEmpty ||
                    manifest.studioModes.contains(mode.id),
              )
              .map((manifest) => manifest.id)
              .toSet();
      descriptors[mode.id] = StudioModeDescriptor(
        id: mode.id,
        label: mode.label,
        tagline: mode.tagline,
        description: mode.description,
        capabilityIds: Set.unmodifiable(capabilityIds),
      );
    }
    return StudioModeRegistry._(Map.unmodifiable(descriptors));
  }

  List<StudioModeDescriptor> get modes =>
      List.unmodifiable(_descriptors.values);

  StudioModeDescriptor require(String modeId) {
    final descriptor = _descriptors[modeId];
    if (descriptor == null) {
      throw ArgumentError.value(modeId, 'modeId', 'Unknown Studio mode');
    }
    return descriptor;
  }

  Set<String> capabilitiesFor(String modeId) => require(modeId).capabilityIds;
}
