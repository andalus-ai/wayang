import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../features/components/component_catalog_entry.dart';
import 'repository_provider.dart';

/// Reusable runtime component contracts exposed by the active Wayang profile.
final componentCatalogProvider =
    FutureProvider<List<ComponentCatalogEntry>>((ref) {
  return ref.watch(repositoryProvider).componentCatalog();
});
