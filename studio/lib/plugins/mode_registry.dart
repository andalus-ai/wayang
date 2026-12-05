import '../data/studio_modes.dart';
import 'capability_manifest.dart';
import 'plugin.dart';

/// Read-only projection of Studio modes and the capabilities available in
/// each mode. It does not enable server features or grant runtime permissions.
class StudioModeDescriptor {
  const StudioModeDescriptor({
    required this.id,
    required this.label,
    required this.tagline,
    required this.description,
    required this.capabilityIds,
  });

  final String id;
  final String label;
  final String tagline;
  final String description;
  final Set<String> capabilityIds;
}

class StudioModeRegistry {
  StudioModeRegistry._(this._descriptors);

  final Map<String, StudioModeDescriptor> _descriptors;

  factory StudioModeRegistry.fromPlugins(List<StudioPlugin> plugins) {
    final manifests = [for (final plugin in plugins) plugin.capabilityManifest];
    final errors = <String>[
      for (var i = 0; i < plugins.length; i++)
        if (plugins[i].id != manifests[i].id)
          'Plugin "${plugins[i].id}" declares capability "${manifests[i].id}".',
      ...validateStudioCapabilityManifests(manifests),
    ];
    if (errors.isNotEmpty) {
      throw ArgumentError('Invalid Studio capability registry: ${errors.join(' ')}');
    }
    final allIds = manifests.map((manifest) => manifest.id).toSet();
    final descriptors = <String, StudioModeDescriptor>{};

    for (final mode in StudioMode.values) {
      final capabilityIds = mode == StudioMode.all
          ? allIds
          : manifests
              .where((manifest) => manifest.studioModes.isEmpty || manifest.studioModes.contains(mode.name))
              .map((manifest) => manifest.id)
              .toSet();
      descriptors[mode.name] = StudioModeDescriptor(
        id: mode.name,
        label: mode.label,
        tagline: mode.tagline,
        description: mode.description,
        capabilityIds: Set.unmodifiable(capabilityIds),
      );
    }
    return StudioModeRegistry._(Map.unmodifiable(descriptors));
  }

  List<StudioModeDescriptor> get modes => List.unmodifiable(_descriptors.values);

  StudioModeDescriptor require(String modeId) {
    final descriptor = _descriptors[modeId];
    if (descriptor == null) {
      throw ArgumentError.value(modeId, 'modeId', 'Unknown Studio mode');
    }
    return descriptor;
  }

  Set<String> capabilitiesFor(String modeId) => require(modeId).capabilityIds;
}
