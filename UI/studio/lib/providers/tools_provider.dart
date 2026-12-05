import 'package:flutter_riverpod/flutter_riverpod.dart';

/// The server's tool types; the types this Studio knows when the server has no tool catalog (an older server) or cannot be reached.
final toolTypesProvider =
    FutureProvider.autoDispose<List<ToolTypeInfo>>((ref) async {
  try {
    final types = await ref.watch(repositoryProvider).toolTypes();
    if (types.isNotEmpty) return types;
  } catch (_) {}
  return fallbackToolTypes();
});

/// Tools already defined by published or draft agents and skills (at most 25 of each), for reuse in the skill and agent forms.
/// A document that cannot be loaded is skipped: this is a convenience, never a blocker.
final reusableToolsProvider =
    FutureProvider.autoDispose<List<ReusableTool>>((ref) async {
  final repo = ref.watch(repositoryProvider);
  final docs = <String, Map<String, dynamic>>{};
  for (final kind in [DefinitionKind.skill, DefinitionKind.agent]) {
    final list = await repo
        .listDefinitions(kind, projectId: ref.watch(activeProjectIdProvider))
        .catchError((Object _) => <DefinitionSummary>[]);
    for (final s in list.take(25)) {
      try {
        docs['${kind.path} ${s.id}'] =
            (await repo.loadForEditing(kind, s.id)).document;
      } catch (_) {}
    }
  }
  return reusableTools(docs);
});
