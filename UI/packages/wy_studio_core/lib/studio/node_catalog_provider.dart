import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'package:wy_schema/wy_schema.dart';

import 'package:wy_studio_core/providers/repository_provider.dart';

/// The node catalog drives the palette and the schema-based property forms.
final nodeCatalogProvider = FutureProvider<List<NodeCatalogEntry>>((ref) {
  return ref.watch(repositoryProvider).nodeCatalog();
});
