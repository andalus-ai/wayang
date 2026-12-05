import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/tokens.dart';

/// Presentation states commonly used by execution-oriented Studio views.
///
/// These values describe how a state should look; the host maps its own
/// runtime lifecycle into this neutral UI vocabulary.
enum WdsExecutionStatus {
  pending,
  queued,
  running,
  succeeded,
  failed,
  skipped,
  cancelled,
  retrying,
}

/// A compact semantic status indicator for a workflow run or step.
class WdsExecutionStatusIndicator extends StatelessWidget {
  const WdsExecutionStatusIndicator({
    super.key,
    required this.status,
    this.label,
    this.compact = false,
    this.showIcon = true,
  });

  final WdsExecutionStatus status;
  final String? label;
  final bool compact;
  final bool showIcon;

  String get _label =>
      label ??
      switch (status) {
        WdsExecutionStatus.pending => 'Pending',
        WdsExecutionStatus.queued => 'Queued',
        WdsExecutionStatus.running => 'Running',
        WdsExecutionStatus.succeeded => 'Succeeded',
        WdsExecutionStatus.failed => 'Failed',
        WdsExecutionStatus.skipped => 'Skipped',
        WdsExecutionStatus.cancelled => 'Cancelled',
        WdsExecutionStatus.retrying => 'Retrying',
      };

  IconData get _icon => switch (status) {
    WdsExecutionStatus.pending => Icons.schedule_rounded,
    WdsExecutionStatus.queued => Icons.hourglass_top_rounded,
    WdsExecutionStatus.running => Icons.play_circle_outline_rounded,
    WdsExecutionStatus.succeeded => Icons.check_circle_outline_rounded,
    WdsExecutionStatus.failed => Icons.error_outline_rounded,
    WdsExecutionStatus.skipped => Icons.skip_next_rounded,
    WdsExecutionStatus.cancelled => Icons.cancel_outlined,
    WdsExecutionStatus.retrying => Icons.refresh_rounded,
  };

  Color _color(ColorScheme colors) => switch (status) {
    WdsExecutionStatus.pending ||
    WdsExecutionStatus.queued ||
    WdsExecutionStatus.skipped ||
    WdsExecutionStatus.cancelled => colors.onSurfaceVariant,
    WdsExecutionStatus.running || WdsExecutionStatus.retrying => colors.primary,
    WdsExecutionStatus.succeeded => colors.tertiary,
    WdsExecutionStatus.failed => colors.error,
  };

  @override
  Widget build(BuildContext context) {
    final color = _color(Theme.of(context).colorScheme);
    return Semantics(
      label: _label,
      child: Container(
        padding: EdgeInsets.symmetric(
          horizontal: compact ? WdsSpacing.sm : WdsSpacing.md,
          vertical: compact ? WdsSpacing.xxs + 1 : WdsSpacing.xs + 1,
        ),
        decoration: BoxDecoration(
          color: color.withValues(alpha: 0.10),
          borderRadius: BorderRadius.circular(WdsRadius.pill),
          border: Border.all(color: color.withValues(alpha: 0.25)),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            if (showIcon) ...[
              Icon(_icon, size: compact ? 12 : 14, color: color),
              const SizedBox(width: WdsSpacing.xs),
            ],
            Text(
              _label,
              style: Theme.of(context).textTheme.labelSmall
                  ?.copyWith(color: color, fontWeight: FontWeight.w700),
            ),
          ],
        ),
      ),
    );
  }
}
