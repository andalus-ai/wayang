import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_schema/wy_schema.dart';

import '../features/projects/provider/project_provider.dart';
import 'repository_provider.dart';

/// Definition summaries per kind (honouring the project filter).
final definitionsProvider = FutureProvider.autoDispose
    .family<List<DefinitionSummary>, DefinitionKind>((ref, kind) {
  final project = ref.watch(activeProjectIdProvider);
  return ref
      .watch(repositoryProvider)
      .listDefinitions(kind, projectId: project);
});
