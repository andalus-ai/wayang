import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../../packages/wy_schema/lib/definitions/definition/node_catalog_entry.dart';
import '../../../../packages/wy_core/lib/repository/repository_provider.dart';

/// The node catalog drives the palette and the schema-based property forms.
final nodeCatalogProvider = FutureProvider<List<NodeCatalogEntry>>((ref) {
  return ref.watch(repositoryProvider).nodeCatalog();
});
