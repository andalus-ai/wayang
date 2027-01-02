import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/legacy.dart';
import 'package:wy_schema/wy_schema.dart';

import 'repository_provider.dart';

/// Currently selected project ID used to scope definition and resource queries.
final activeProjectIdProvider = StateProvider<String?>((ref) => null);

/// All projects visible in the active workspace.
final projectsProvider = FutureProvider.autoDispose<List<Project>>((ref) {
  return ref.watch(repositoryProvider).listProjects();
});

/// Definition summaries per kind (honouring the project filter).
final definitionsProvider = FutureProvider.autoDispose
    .family<List<DefinitionSummary>, DefinitionKind>((ref, kind) {
      final project = ref.watch(activeProjectIdProvider);
      return ref
          .watch(repositoryProvider)
          .listDefinitions(kind, projectId: project);
    });
