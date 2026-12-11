import 'package:flutter/material.dart';

/// Authoring views over one canonical agent definition.
enum AgentWorkspaceMode { basic, visual, pro }

/// Selects the Agent Builder authoring experience.
///
/// Visual opens the Agent Blueprint projection over the shared agent draft.
class AgentWorkspaceModeSelector extends StatelessWidget {
  const AgentWorkspaceModeSelector({
    super.key,
    required this.mode,
    required this.onChanged,
  });

  final AgentWorkspaceMode mode;
  final ValueChanged<AgentWorkspaceMode> onChanged;

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      children: [
        Text(
          'AUTHORING MODE',
          style: Theme.of(context).textTheme.labelSmall?.copyWith(
                letterSpacing: 0.8,
                fontWeight: FontWeight.w600,
              ),
        ),
        const SizedBox(height: 6),
        SegmentedButton<AgentWorkspaceMode>(
          key: const ValueKey('agent-workspace-mode-selector'),
          showSelectedIcon: false,
          segments: const [
            ButtonSegment(
              value: AgentWorkspaceMode.basic,
              icon: Icon(Icons.auto_awesome_outlined, size: 16),
              label: Text('Basic'),
            ),
            ButtonSegment(
              value: AgentWorkspaceMode.visual,
              icon: Icon(Icons.account_tree_outlined, size: 16),
              label: Text('Visual'),
            ),
            ButtonSegment(
              value: AgentWorkspaceMode.pro,
              icon: Icon(Icons.code_rounded, size: 16),
              label: Text('Pro'),
            ),
          ],
          selected: {mode},
          onSelectionChanged: (selection) {
            final selected = selection.first;
            if (selected != AgentWorkspaceMode.visual) {
              onChanged(selected);
            }
          },
        ),
        const SizedBox(height: 6),
        Text(
          'Basic guides you through forms. Visual arranges configured capabilities. '
          'Pro exposes the canonical JSON.',
          style: Theme.of(context).textTheme.bodySmall,
        ),
      ],
    );
  }
}
