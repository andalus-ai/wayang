import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../agent/agent_choice.dart';

/// Every saved agent in every project, for choosing the agent a process step runs. Deliberately ignores the project filter: an agent
/// saved in another project is a valid choice.
final agentChoicesProvider = FutureProvider.autoDispose<List<AgentChoice>>((
  ref,
) async {
  final repo = ref.watch(repositoryProvider);
  final defs = await repo.listDefinitions(DefinitionKind.agent);
  final projects = await repo.listProjects().catchError(
    (Object _) => <Project>[],
  );
  return agentChoices(
    defs,
    projects,
    currentProject: ref.watch(activeProjectIdProvider),
  );
});
