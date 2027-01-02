import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_schema/wy_schema.dart';
import 'package:wds/wds.dart';

import 'package:wy_studio_runs/runs/core/run_view.dart';
import 'package:wy_studio_runs/runs/core/task_view.dart';

class DashboardMetrics extends StatelessWidget {
  const DashboardMetrics({
    super.key,
    required this.definitions,
    required this.runs,
    required this.tasks,
    required this.executes,
  });

  final Map<DefinitionKind, AsyncValue<List<DefinitionSummary>>> definitions;
  final AsyncValue<List<RunView>> runs;
  final AsyncValue<List<TaskView>> tasks;
  final AsyncValue<bool> executes;

  @override
  Widget build(BuildContext context) {
    final kinds = [
      DefinitionKind.agent,
      DefinitionKind.process,
      DefinitionKind.decision,
      DefinitionKind.pipeline,
      DefinitionKind.skill,
    ];
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          'Workspace metrics',
          style: Theme.of(context).textTheme.titleLarge,
        ),
        const SizedBox(height: 12),
        Wrap(
          spacing: 10,
          runSpacing: 10,
          children: [
            for (final kind in kinds)
              _MetricTile(label: kind.label, value: _count(definitions[kind])),
            if (executes.maybeWhen(
              data: (value) => value,
              orElse: () => false,
            )) ...[
              _MetricTile(label: 'Runs', value: _count(runs)),
              _MetricTile(label: 'Waiting tasks', value: _count(tasks)),
            ],
          ],
        ),
      ],
    );
  }

  String _count<T>(AsyncValue<List<T>>? state) => state == null
      ? '—'
      : state.when(
          data: (items) => '${items.length}',
          loading: () => '…',
          error: (_, __) => 'Unavailable',
        );
}

class _MetricTile extends StatelessWidget {
  const _MetricTile({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) => SizedBox(
    width: 160,
    child: WdsSurface(
      padding: const EdgeInsets.all(14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(value, style: Theme.of(context).textTheme.headlineSmall),
          const SizedBox(height: 4),
          Text(label, style: Theme.of(context).textTheme.bodySmall),
        ],
      ),
    ),
  );
}
