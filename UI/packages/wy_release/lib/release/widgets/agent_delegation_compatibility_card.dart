import 'package:material_ui/material_ui.dart';

import '../models/release_plan.dart';

/// Displays only the compatibility assessment supplied by the publisher.
/// An empty assessment intentionally renders nothing; Studio never infers
/// support from the agent catalog or authored tool configuration.
class AgentDelegationCompatibilityCard extends StatelessWidget {
  const AgentDelegationCompatibilityCard({super.key, required this.plan});

  final ReleasePlan plan;

  @override
  Widget build(BuildContext context) {
    final assessment = plan.agentDelegation;
    if (assessment.isEmpty) return const SizedBox.shrink();

    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final status = plan.delegationStatus;
    final (label, icon, color) = switch (status) {
      'SUPPORTED' => ('Supported', Icons.verified_outlined, colors.primary),
      'UNVERIFIED' => (
          'Unverified',
          Icons.warning_amber_rounded,
          colors.tertiary
        ),
      'UNSUPPORTED' => (
          'Unsupported',
          Icons.block_outlined,
          colors.error
        ),
      _ => ('Status unavailable', Icons.help_outline, colors.onSurfaceVariant),
    };

    return Card(
      margin: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Icon(icon, color: color),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    'Agent delegation compatibility',
                    style: theme.textTheme.titleSmall
                        ?.copyWith(fontWeight: FontWeight.w700),
                  ),
                ),
                Chip(
                  avatar: Icon(icon, size: 16, color: color),
                  label: Text(label),
                  visualDensity: VisualDensity.compact,
                ),
              ],
            ),
            const SizedBox(height: 8),
            _field(context, 'Release target', plan.delegationTarget),
            if (plan.delegationEngine != null)
              _field(context, 'Engine', plan.delegationEngine!),
            if (plan.delegationRuntimePath.isNotEmpty)
              _field(context, 'Runtime path', plan.delegationRuntimePath),
            if (plan.delegationReason.isNotEmpty) ...[
              const SizedBox(height: 8),
              Text(
                plan.delegationReason,
                style: theme.textTheme.bodyMedium,
              ),
            ],
            if (plan.delegationEvidence.isNotEmpty) ...[
              const SizedBox(height: 8),
              Text(
                'Verification evidence',
                style: theme.textTheme.labelLarge,
              ),
              const SizedBox(height: 4),
              Text(
                plan.delegationEvidence,
                style: theme.textTheme.bodySmall
                    ?.copyWith(color: colors.onSurfaceVariant),
              ),
            ],
            if (status == 'UNVERIFIED') ...[
              const SizedBox(height: 10),
              Text(
                'Build generation is available, but this target has not been verified against its deployment environment. Do not treat it as production-verified.',
                style: theme.textTheme.bodySmall
                    ?.copyWith(color: colors.onSurfaceVariant),
              ),
            ],
          ],
        ),
      ),
    );
  }

  Widget _field(BuildContext context, String label, String value) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.only(top: 4),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          SizedBox(
            width: 112,
            child: Text(
              label,
              style: theme.textTheme.labelMedium
                  ?.copyWith(color: theme.colorScheme.onSurfaceVariant),
            ),
          ),
          Expanded(child: SelectableText(value)),
        ],
      ),
    );
  }
}
