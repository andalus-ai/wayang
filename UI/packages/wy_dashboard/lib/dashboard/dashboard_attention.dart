import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wds/wds.dart';

import 'package:wy_studio_core/providers/navigation_provider.dart';
import 'package:wy_studio_runs/runs/core/task_view.dart';

class DashboardAttention extends ConsumerWidget {
  const DashboardAttention({super.key, required this.tasks});

  final AsyncValue<List<TaskView>> tasks;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final humanTasks = tasks.maybeWhen(
      data: (items) =>
          items.where((task) => task.kind == 'human').take(4).toList(),
      orElse: () => const <TaskView>[],
    );
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            Expanded(
              child: Text(
                'Needs your attention',
                style: Theme.of(context).textTheme.titleLarge,
              ),
            ),
            TextButton(
              onPressed: () =>
                  ref.read(selectedNavKeyProvider.notifier).state = 'tasks',
              child: const Text('Open inbox'),
            ),
          ],
        ),
        const SizedBox(height: 8),
        if (tasks.isLoading)
          const LinearProgressIndicator()
        else if (tasks.hasError)
          const WdsEmptyState(
            icon: Icons.cloud_off_outlined,
            title: 'Tasks unavailable',
            description:
                'The task inbox could not be loaded. Open it to retry.',
          )
        else if (humanTasks.isEmpty)
          const WdsEmptyState(
            icon: Icons.task_alt_rounded,
            title: 'Nothing needs your attention',
            description: 'Human tasks waiting for review will appear here.',
          )
        else
          WdsSurface(
            padding: EdgeInsets.zero,
            child: Column(
              children: [
                for (var index = 0; index < humanTasks.length; index++) ...[
                  if (index > 0) const Divider(height: 1),
                  ListTile(
                    leading: const Icon(Icons.assignment_ind_outlined),
                    title: Text(
                      humanTasks[index].title ?? humanTasks[index].nodeId,
                    ),
                    subtitle: Text('Run ${humanTasks[index].runId}'),
                    onTap: () {
                      ref.read(selectedNavKeyProvider.notifier).state = 'tasks';
                    },
                  ),
                ],
              ],
            ),
          ),
      ],
    );
  }
}
