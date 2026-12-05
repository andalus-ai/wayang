import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/tokens.dart';

/// Compact, theme-aware label for grouping content inside editor panels.
///
/// This is intentionally smaller than [WdsSectionHeader] and does not imply
/// inspector expansion or other interaction. The host owns the trailing slot.
class WdsPanelSectionLabel extends StatelessWidget {
  const WdsPanelSectionLabel(
    this.label, {
    super.key,
    this.trailing,
    this.bottomSpacing = WdsSpacing.sm,
  });

  final String label;
  final Widget? trailing;
  final double bottomSpacing;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final labelStyle = theme.textTheme.labelSmall?.copyWith(
      fontSize: 11,
      fontWeight: FontWeight.w700,
      letterSpacing: 0.8,
      color: theme.colorScheme.onSurfaceVariant,
    );

    return Padding(
      padding: EdgeInsets.only(bottom: bottomSpacing),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.center,
        children: [
          Expanded(
            child: Text(
              label.toUpperCase(),
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: labelStyle,
            ),
          ),
          if (trailing != null) ...[
            const SizedBox(width: WdsSpacing.sm),
            trailing!,
          ],
        ],
      ),
    );
  }
}
