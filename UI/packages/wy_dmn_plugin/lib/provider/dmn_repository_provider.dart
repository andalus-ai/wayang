import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../dmn_repository.dart';

/// The DMN plugin's persistence capability, supplied by its host application.
final dmnRepositoryPortProvider = Provider<DmnRepositoryPort>(
  (ref) => throw StateError(
    'DmnRepositoryPort must be supplied by the host application.',
  ),
);
