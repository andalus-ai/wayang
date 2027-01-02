import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wds/wds.dart';

import 'package:wy_studio_core/providers/navigation_provider.dart';
import 'package:wy_studio_core/studio/studio_modes.dart';

class DashboardQuickActions extends ConsumerWidget {
  const DashboardQuickActions({super.key, required this.mode});

  final StudioMode mode;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final actions = [
      _Action('agents', 'Create an agent', Icons.smart_toy_outlined),
      _Action('skills', 'Create a skill', Icons.auto_awesome_outlined),
      _Action('bpmn', 'Design a process', Icons.account_tree_outlined),
      _Action('dmn', 'Create a decision', Icons.rule_folder_outlined),
      _Action('pipelines', 'Build a pipeline', Icons.alt_route_rounded),
      _Action('mcp', 'Connect MCP', Icons.hub_outlined),
      _Action('channels', 'Configure a channel', Icons.forum_outlined),
    ].where((action) => mode.shows(action.key)).toList();

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text('Quick actions', style: Theme.of(context).textTheme.titleLarge),
        const SizedBox(height: 12),
        LayoutBuilder(
          builder: (context, constraints) {
            final columns = constraints.maxWidth >= 900
                ? 3
                : constraints.maxWidth >= 560
                ? 2
                : 1;
            return GridView.builder(
              shrinkWrap: true,
              physics: const NeverScrollableScrollPhysics(),
              itemCount: actions.length,
              gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
                crossAxisCount: columns,
                mainAxisExtent: 72,
                crossAxisSpacing: 10,
                mainAxisSpacing: 10,
              ),
              itemBuilder: (context, index) {
                final action = actions[index];
                return _QuickActionTile(
                  action: action,
                  onPressed: () =>
                      ref.read(selectedNavKeyProvider.notifier).state =
                          action.key,
                );
              },
            );
          },
        ),
      ],
    );
  }
}

class _QuickActionTile extends StatelessWidget {
  const _QuickActionTile({required this.action, required this.onPressed});

  final _Action action;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) => WdsSurface(
    padding: EdgeInsets.zero,
    child: ListTile(
      key: ValueKey('dashboard-action-${action.key}'),
      leading: Icon(action.icon),
      title: Text(action.label),
      trailing: const Icon(Icons.arrow_forward_rounded, size: 18),
      onTap: onPressed,
    ),
  );
}

class _Action {
  const _Action(this.key, this.label, this.icon);

  final String key;
  final String label;
  final IconData icon;
}
