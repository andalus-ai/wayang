import 'package:flutter/material.dart';

/// Authoring views over one canonical agent definition.
enum AgentWorkspaceMode { basic, visual, pro }

/// Selects the Agent Builder authoring experience.
///
/// Visual remains discoverable but disabled until the Agent Blueprint canvas
/// is implemented. It must not fall back to the Basic form while claiming to
/// be a visual editor.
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
              enabled: false,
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
          'Basic guides you through the current editor. Pro exposes the '
          'canonical JSON. Visual (Agent Blueprint) is coming in a later '
          'milestone.',
          style: Theme.of(context).textTheme.bodySmall,
        ),
      ],
    );
  }
}
