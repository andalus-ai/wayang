import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/theme.dart';
import 'package:wy_core/theme/tokens.dart';

enum WdsBadgeTone { neutral, brand, success, warning, danger, info }

/// Semantic badge. Use tones for meaning, not decoration.
class WdsBadge extends StatelessWidget {
  const WdsBadge({
    super.key,
    required this.label,
    this.tone = WdsBadgeTone.neutral,
    this.dense = false,
    this.icon,
  });
  final String label;
  final WdsBadgeTone tone;
  final bool dense;
  final IconData? icon;
  Color _toneColor(ThemeData theme) {
    if (theme.brightness == Brightness.light) {
      // The vivid semantic palette is designed for dark surfaces. Use darker
      // foregrounds in light mode so badge labels retain readable contrast
      // against their lightly tinted backgrounds.
      return switch (tone) {
        WdsBadgeTone.neutral => theme.colorScheme.onSurface.withValues(
          alpha: 0.72,
        ),
        WdsBadgeTone.brand => const Color(0xFF5746C8),
        WdsBadgeTone.success => const Color(
          0xFF0F6337,
        ), // darker foreground keeps the tinted light badge above 4.5:1
        WdsBadgeTone.warning => const Color(0xFF855400),
        WdsBadgeTone.danger => const Color(0xFFB4233C),
        WdsBadgeTone.info => const Color(0xFF145EA8),
      };
    }
    return switch (tone) {
      WdsBadgeTone.neutral => theme.colorScheme.onSurface.withValues(
        alpha: 0.75,
      ),
      WdsBadgeTone.brand => theme.colorScheme.primary,
      WdsBadgeTone.success => AppColors.success,
      WdsBadgeTone.warning => AppColors.warning,
      WdsBadgeTone.danger => AppColors.danger,
      WdsBadgeTone.info => AppColors.info,
    };
  }

  @override
  Widget build(BuildContext context) {
    final color = _toneColor(Theme.of(context));
    return Container(
      padding: EdgeInsets.symmetric(
        horizontal: dense ? WdsSpacing.sm : WdsSpacing.md,
        vertical: dense ? 3 : WdsSpacing.xs + 1,
      ),
      decoration: BoxDecoration(
        color: color.withValues(alpha: 0.12),
        borderRadius: BorderRadius.circular(WdsRadius.pill),
        border: Border.all(color: color.withValues(alpha: 0.28)),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (icon != null) ...[
            Icon(icon, size: dense ? 11 : 13, color: color),
            const SizedBox(width: WdsSpacing.xs),
          ] else
            Container(
              width: 6,
              height: 6,
              margin: const EdgeInsets.only(right: WdsSpacing.sm - 2),
              decoration: BoxDecoration(color: color, shape: BoxShape.circle),
            ),
          Text(
            label,
            style: TextStyle(
              color: color,
              fontSize: dense ? 10.5 : 11.5,
              fontWeight: FontWeight.w700,
              letterSpacing: 0.15,
            ),
          ),
        ],
      ),
    );
  }
}
