import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_agent_core/model/tool_type_infoe.dart';
import 'package:wy_agent_core/services/agent_services.dart'
    show ReusableTool, fallbackToolTypes, reusableTools;
import 'package:wy_schema/wy_schema.dart'
    hide ReusableTool, ToolTypeInfo, fallbackToolTypes, reusableTools;

import 'definition_provider.dart';
import 'repository_provider.dart';

/// The server's tool types; the types this Studio knows when the server has no
/// tool catalog (an older server) or cannot be reached.
final toolTypesProvider = FutureProvider.autoDispose<List<ToolTypeInfo>>((
  ref,
) async {
  try {
    final types = await ref.watch(repositoryProvider).toolTypes();
    if (types.isNotEmpty) return types;
  } catch (_) {}
  return fallbackToolTypes();
});

/// Tools already defined by published or draft agents and skills (at most 25
/// of each), for reuse in the skill and agent forms. Unreadable documents are
/// skipped: this is a convenience, never a blocker.
final reusableToolsProvider = FutureProvider.autoDispose<List<ReusableTool>>((
  ref,
) async {
  final repo = ref.watch(repositoryProvider);
  final docs = <String, Map<String, dynamic>>{};
  final projectId = ref.watch(activeProjectIdProvider);
  for (final kind in [DefinitionKind.skill, DefinitionKind.agent]) {
    final definitions = await repo
        .listDefinitions(kind, projectId: projectId)
        .catchError((Object _) => <DefinitionSummary>[]);
    for (final summary in definitions.take(25)) {
      try {
        docs['${kind.path} ${summary.id}'] = (await repo.loadForEditing(
          kind,
          summary.id,
        )).document;
      } catch (_) {
        // A broken document must not prevent other tools from being reused.
      }
    }
  }
  return reusableTools(docs);
});
