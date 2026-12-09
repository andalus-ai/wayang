import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wds/wds.dart';

import '../../providers/navigation_provider.dart';
import '../../providers/run_provider.dart';
import '../runs/core/task_view.dart';

/// Studio overview. Content is split into small sections so this screen remains
/// an assembly point rather than owning dashboard presentation and behavior.
class DashboardScreen extends ConsumerWidget {
  const DashboardScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final tasks = ref.watch(tasksProvider);
    return ListView(
      padding: const EdgeInsets.all(20),
      children: [
        Text(
          'Build, connect and automate in one workspace.',
          style: Theme.of(context).textTheme.titleMedium,
        ),
        const SizedBox(height: 16),
        const _WorkspaceStatus(),
        const SizedBox(height: 20),
        _DashboardQuickActions(
          onNavigate: (section) =>
              ref.read(selectedNavKeyProvider.notifier).state = section,
        ),
        const SizedBox(height: 20),
        _NeedsAttention(
          tasks: tasks,
          onOpenInbox: () =>
              ref.read(selectedNavKeyProvider.notifier).state = 'tasks',
        ),
      ],
    );
  }
}

class _WorkspaceStatus extends StatelessWidget {
  const _WorkspaceStatus();

  @override
  Widget build(BuildContext context) => WdsSurface(
        child: Row(
          children: [
            const Icon(Icons.check_circle_outline_rounded,
                color: Colors.green),
            const SizedBox(width: 10),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text('Workspace connected',
                      style: Theme.of(context).textTheme.titleSmall),
                  Text('Your Studio workspace is ready.',
                      style: Theme.of(context).textTheme.bodySmall),
                ],
              ),
            ),
          ],
        ),
      );
}

class _DashboardQuickActions extends StatelessWidget {
  const _DashboardQuickActions({required this.onNavigate});

  final ValueChanged<String> onNavigate;

  @override
  Widget build(BuildContext context) => WdsSurface(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text('Quick actions',
                style: Theme.of(context).textTheme.titleMedium),
            const SizedBox(height: 12),
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: [
                WdsButton(
                  key: const ValueKey('dashboard-action-mcp'),
                  label: 'Connect MCP',
                  icon: Icons.hub_outlined,
                  variant: WdsButtonVariant.secondary,
                  onPressed: () => onNavigate('mcp'),
                ),
                WdsButton(
                  key: const ValueKey('dashboard-action-skills'),
                  label: 'Create a skill',
                  icon: Icons.auto_awesome_outlined,
                  variant: WdsButtonVariant.secondary,
                  onPressed: () => onNavigate('skills'),
                ),
                WdsButton(
                  key: const ValueKey('dashboard-action-agents'),
                  label: 'Create an agent',
                  icon: Icons.smart_toy_outlined,
                  variant: WdsButtonVariant.secondary,
                  onPressed: () => onNavigate('agents'),
                ),
              ],
            ),
          ],
        ),
      );
}

class _NeedsAttention extends StatelessWidget {
  const _NeedsAttention({
    required this.tasks,
    required this.onOpenInbox,
  });

  final AsyncValue<List<TaskView>> tasks;
  final VoidCallback onOpenInbox;

  @override
  Widget build(BuildContext context) => WdsSurface(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text('Needs your attention',
                style: Theme.of(context).textTheme.titleMedium),
            const SizedBox(height: 8),
            tasks.when(
              loading: () => const LinearProgressIndicator(),
              error: (_, __) => const Text('Pending tasks could not be loaded.'),
              data: (items) {
                final pending = items
                    .where((task) => task.kind == 'human')
                    .take(5)
                    .toList();
                if (pending.isEmpty) {
                  return const Text('No pending human tasks.');
                }
                return Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    for (final task in pending)
                      ListTile(
                        contentPadding: EdgeInsets.zero,
                        leading: const Icon(Icons.assignment_ind_outlined),
                        title: Text(task.title ?? task.nodeId),
                        subtitle: Text('Run ' + task.runId),
                      ),
                    TextButton(
                      onPressed: onOpenInbox,
                      child: const Text('Open inbox'),
                    ),
                  ],
                );
              },
            ),
          ],
        ),
      );
}
