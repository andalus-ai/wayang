import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../dmn_catalog.dart';

/// The host supplies the decision-table catalog capability.
final dmnCatalogPortProvider = Provider<DmnCatalogPort>(
  (ref) => throw StateError(
    'DmnCatalogPort must be supplied by the host application.',
  ),
);
