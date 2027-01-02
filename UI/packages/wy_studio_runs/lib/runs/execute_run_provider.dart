import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'package:wy_studio_core/providers/repository_provider.dart';

/// False on a design-only server: Studio then hides the run, task and timer screens (the server would refuse them with 409).
final executesProvider = FutureProvider<bool>(
  (ref) => ref.watch(repositoryProvider).executes(),
);
