import 'package:material_ui/material_ui.dart';

import 'agent_blueprint_model.dart';

class AgentBlueprintInspector extends StatelessWidget {
  const AgentBlueprintInspector({
    super.key,
    required this.node,
    required this.onMove,
  });

  final AgentBlueprintNode? node;
  final ValueChanged<Offset> onMove;

  @override
  Widget build(BuildContext context) {
    final selected = node;
    return Container(
      width: 248,
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: Theme.of(context).colorScheme.surface,
        border: Border.all(color: Theme.of(context).dividerColor),
        borderRadius: BorderRadius.circular(14),
      ),
      child: selected == null
          ? const Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Icon(Icons.touch_app_outlined),
                SizedBox(height: 12),
                Text('Select a block', style: TextStyle(fontWeight: FontWeight.w600)),
                SizedBox(height: 6),
                Text('Choose a block on the blueprint to inspect its role.'),
              ],
            )
          : Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(selected.zone.label.toUpperCase(),
                    style: Theme.of(context).textTheme.labelSmall),
                const SizedBox(height: 10),
                Text(selected.title,
                    style: Theme.of(context).textTheme.titleMedium),
                const SizedBox(height: 8),
                Text(selected.description),
                const SizedBox(height: 16),
                const Divider(),
                const SizedBox(height: 8),
                const Text('Move block', style: TextStyle(fontWeight: FontWeight.w600)),
                const SizedBox(height: 6),
                Wrap(
                  spacing: 4,
                  children: [
                    IconButton(tooltip: 'Move left', onPressed: () => onMove(const Offset(-24, 0)), icon: const Icon(Icons.arrow_left)),
                    IconButton(tooltip: 'Move right', onPressed: () => onMove(const Offset(24, 0)), icon: const Icon(Icons.arrow_right)),
                    IconButton(tooltip: 'Move up', onPressed: () => onMove(const Offset(0, -24)), icon: const Icon(Icons.arrow_upward)),
                    IconButton(tooltip: 'Move down', onPressed: () => onMove(const Offset(0, 24)), icon: const Icon(Icons.arrow_downward)),
                  ],
                ),
                const SizedBox(height: 8),
                Text(
                  'Configuration stays in the shared agent definition. Use Basic or Pro to edit fields; this first Blueprint view changes layout only.',
                  style: Theme.of(context).textTheme.bodySmall,
                ),
              ],
            ),
    );
  }
}
