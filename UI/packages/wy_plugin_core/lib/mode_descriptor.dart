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