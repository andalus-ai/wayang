import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../features/api/api_client.dart';
import '../features/studio/wayang_repository.dart';
import 'api_config_provider.dart';
import '../registry.dart';

/// Application composition seam between Studio features and the Wayang API.
///
/// The repository is constructed by the Studio host because it depends on
/// Studio-owned API configuration and feature models. Neutral UI packages
/// must not depend on this provider or on the repository implementation.
final repositoryProvider = Provider<WayangRepository>((ref) {
  return WayangRepository(
    ApiClient(ref.watch(apiConfigProvider)),
    capabilityManifests:
        ref.watch(studioPluginCatalogProvider).capabilityManifests,
  );
});
