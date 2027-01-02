import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_schema/wy_schema.dart';

import 'package:wy_studio_core/providers/definition_provider.dart';
import 'package:wy_studio_core/providers/run_provider.dart';
import 'package:wy_studio_runs/runs/execute_run_provider.dart';
import 'package:wy_studio_core/studio/studio_provider.dart';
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

    return ListView(
      padding: const EdgeInsets.all(20),
      children: [
        DashboardHero(mode: mode, executes: executes),
        const SizedBox(height: 16),
        DashboardConnection(connected: _workspaceConnected(definitions.values)),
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

/// One successful definition request proves API reachability; execution endpoints
/// may legitimately be unavailable on a design-only server.
bool? _workspaceConnected(
  Iterable<AsyncValue<List<DefinitionSummary>>> definitions,
) {
  final states = definitions.toList();
  if (states.any((state) => state.hasValue)) return true;
  if (states.isNotEmpty && states.every((state) => state.hasError))
    return false;
  return null;
}
