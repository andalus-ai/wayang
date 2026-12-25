import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/semantic_colors.dart';
import 'package:wy_core/theme/tokens.dart';

enum WdsAlertTone { neutral, info, success, warning, danger }

/// Inline feedback with a semantic tone and optional recovery action.
///
/// This widget presents feedback only; retry, dismissal and recovery behavior
/// remain owned by the host feature.
class WdsAlert extends StatelessWidget {
  const WdsAlert({
    super.key,
    required this.message,
    this.title,
    this.tone = WdsAlertTone.info,
    this.icon,
    this.action,
    this.onDismiss,
  });

  final String message;
  final String? title;
  final WdsAlertTone tone;
  final IconData? icon;
  final Widget? action;
  final VoidCallback? onDismiss;

  @override
  Widget build(BuildContext context) {
    final colors = WdsSemanticColors.of(context);
    final (foreground, background, defaultIcon) = switch (tone) {
      WdsAlertTone.neutral => (
        colors.textSecondary,
        colors.surfaceSubtle,
        Icons.info_outline_rounded,
      ),
      WdsAlertTone.info => (
        colors.info,
        colors.info.withValues(alpha: 0.09),
        Icons.info_outline_rounded,
      ),
      WdsAlertTone.success => (
        colors.success,
        colors.success.withValues(alpha: 0.09),
        Icons.check_circle_outline_rounded,
      ),
      WdsAlertTone.warning => (
        colors.warning,
        colors.warning.withValues(alpha: 0.10),
        Icons.warning_amber_rounded,
      ),
      WdsAlertTone.danger => (
        colors.danger,
        colors.danger.withValues(alpha: 0.09),
        Icons.error_outline_rounded,
      ),
    };

    return Semantics(
      liveRegion: true,
      child: Container(
        padding: const EdgeInsets.all(WdsSpacing.md),
        decoration: BoxDecoration(
          color: background,
          borderRadius: BorderRadius.circular(WdsRadius.md),
          border: Border.all(color: foreground.withValues(alpha: 0.24)),
        ),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Icon(icon ?? defaultIcon, color: foreground, size: 20),
            const SizedBox(width: WdsSpacing.md),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  if (title != null) ...[
                    Text(
                      title!,
                      style: Theme.of(context).textTheme.titleSmall
                          ?.copyWith(color: colors.textPrimary),
                    ),
                    const SizedBox(height: WdsSpacing.xxs),
                  ],
                  Text(
                    message,
                    style: Theme.of(context).textTheme.bodySmall
                        ?.copyWith(color: colors.textSecondary),
                  ),
                  if (action != null) ...[
                    const SizedBox(height: WdsSpacing.sm),
                    Align(alignment: Alignment.centerLeft, child: action!),
                  ],
                ],
              ),
            ),
            if (onDismiss != null) ...[
              const SizedBox(width: WdsSpacing.xs),
              IconButton(
                tooltip: 'Dismiss',
                visualDensity: VisualDensity.compact,
                constraints: const BoxConstraints(minWidth: 32, minHeight: 32),
                padding: EdgeInsets.zero,
                onPressed: onDismiss,
                icon: const Icon(Icons.close_rounded, size: 18),
              ),
            ],
          ],
        ),
      ),
    );
  }
}
