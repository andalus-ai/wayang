import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_schema/wy_schema.dart';

import '../../providers/definition_provider.dart';
import '../../providers/navigation_provider.dart';
import '../../providers/run_provider.dart';
import '../runs/execute_run_provider.dart';
import '../studio/studio_provider.dart';

/// Operational landing page assembled from existing read-only providers.
class DashboardScreen extends ConsumerWidget {
  const DashboardScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final mode = ref.watch(effectiveModeProvider);
    final executes = ref.watch(executesProvider);
    final definitions = [
      for (final kind in DefinitionKind.values)
        (kind, ref.watch(definitionsProvider(kind))),
    ];
    final runs = ref.watch(runsProvider);
    final tasks = ref.watch(tasksProvider);
    return ListView(
      padding: const EdgeInsets.all(24),
      children: [
        Text(mode.label, style: Theme.of(context).textTheme.headlineMedium),
        const SizedBox(height: 8),
        Text(mode.description),
        const SizedBox(height: 24),
        Text('Workspace overview', style: Theme.of(context).textTheme.titleLarge),
        const SizedBox(height: 12),
        Wrap(spacing: 12, runSpacing: 12, children: [
          for (final entry in definitions)
            _Metric(label: entry.$1.label, value: _count(entry.$2)),
          if (executes.maybeWhen(data: (v) => v, orElse: () => false)) ...[
            _Metric(label: 'Runs', value: _count(runs)),
            _Metric(label: 'Tasks', value: _count(tasks)),
          ],
        ]),
        const SizedBox(height: 24),
        Text('Quick actions', style: Theme.of(context).textTheme.titleLarge),
        const SizedBox(height: 8),
        Wrap(spacing: 8, runSpacing: 8, children: [
          for (final key in ['agents', 'skills', 'bpmn', 'dmn', 'pipelines', 'mcp'])
            if (mode.shows(key))
              OutlinedButton(
                onPressed: () => ref.read(selectedNavKeyProvider.notifier).state = key,
                child: Text('Open $key'),
              ),
        ]),
      ],
    );
  }

  String _count<T>(AsyncValue<List<T>> state) => state.when(
        data: (items) => '${items.length}',
        loading: () => '…',
        error: (_, __) => 'Unavailable',
      );
}

class _Metric extends StatelessWidget {
  const _Metric({required this.label, required this.value});
  final String label;
  final String value;

  @override
  Widget build(BuildContext context) => SizedBox(
        width: 150,
        child: Card(
          child: Padding(
            padding: const EdgeInsets.all(16),
            child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
              Text(value, style: Theme.of(context).textTheme.headlineSmall),
              const SizedBox(height: 4),
              Text(label),
            ]),
          ),
        ),
      );
}
