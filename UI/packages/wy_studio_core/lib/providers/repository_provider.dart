import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_network/api/api_client.dart';
import 'package:wy_plugin_core/plugins/capability_manifest.dart';

import '../studio/wayang_repository.dart';
import 'api_config_provider.dart';

/// Host-supplied capability manifests used to enrich the repository catalog.
/// Overridden at startup by the Studio host composition root.
final studioCapabilityManifestsProvider =
    Provider<List<StudioCapabilityManifest>>((ref) => const []);

/// Application composition seam between Studio features and the Wayang API.
final repositoryProvider = Provider<WayangRepository>((ref) {
  return WayangRepository(
    ApiClient(ref.watch(apiConfigProvider)),
    capabilityManifests: ref.watch(studioCapabilityManifestsProvider),
  );
});
