import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_schema/wy_schema.dart';

import '../../providers/definition_provider.dart';
import '../../providers/navigation_provider.dart';
import '../../providers/run_provider.dart';
import '../runs/core/run_view.dart';
import '../runs/core/task_view.dart';
import '../runs/execute_run_provider.dart';
import '../studio/studio_provider.dart';
import 'dashboard_attention.dart';
import 'dashboard_connection.dart';
import 'dashboard_hero.dart';
import 'dashboard_metrics.dart';
import 'dashboard_quick_actions.dart';

/// Operational landing page composed from small, independently testable sections.
/// It is a read model over existing providers; it adds no API or dashboard state.
class DashboardScreen extends ConsumerWidget {
  const DashboardScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final mode = ref.watch(effectiveModeProvider);
    final executes = ref.watch(executesProvider);
    final runs = ref.watch(runsProvider);
    final tasks = ref.watch(tasksProvider);
    final definitions = {
      for (final kind in DefinitionKind.values)
        kind: ref.watch(definitionsProvider(kind)),
    };
    final connected = _workspaceConnected(runs, tasks, definitions.values);

    return ListView(
      padding: const EdgeInsets.all(20),
      children: [
        DashboardHero(mode: mode, executes: executes),
        const SizedBox(height: 16),
        DashboardConnection(connected: connected),
        const SizedBox(height: 24),
        DashboardQuickActions(mode: mode),
        const SizedBox(height: 24),
        DashboardMetrics(
          definitions: definitions,
          runs: runs,
          tasks: tasks,
          executes: executes,
        ),
        const SizedBox(height: 24),
        DashboardAttention(tasks: tasks),
      ],
    );
  }
}

bool _workspaceConnected(
  AsyncValue<List<RunView>> runs,
  AsyncValue<List<TaskView>> tasks,
  Iterable<AsyncValue<List<DefinitionSummary>>> definitions,
) {
  final states = [runs, tasks, ...definitions];
  return states.every((state) => state.hasValue);
}
