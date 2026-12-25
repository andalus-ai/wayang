import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/legacy.dart';
import 'package:wy_schema/wy_schema.dart';

import '../../../providers/repository_provider.dart';
import '../project_contents.dart';

final projectsProvider = FutureProvider.autoDispose<List<Project>>((ref) {
  return ref.watch(repositoryProvider).listProjects();
});

/// What each project holds, from the definition lists of every kind. A kind that cannot be listed counts as none, so one failing
/// request does not hide the rest.
final projectContentsProvider =
    FutureProvider.autoDispose<Map<String?, ProjectContents>>((ref) async {
  final repo = ref.watch(repositoryProvider);
  final lists = await Future.wait([
    for (final k in DefinitionKind.values)
      repo.listDefinitions(k).catchError((Object _) => <DefinitionSummary>[]),
  ]);
  return projectContents([for (final l in lists) ...l]);
});

/// Optional project filter for the explorers (null = all).
final activeProjectIdProvider = StateProvider<String?>((ref) => null);
