import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/semantic_colors.dart';
import 'package:wy_core/theme/tokens.dart';

/// A determinate or indeterminate progress bar with optional accessible label.
class WdsProgressBar extends StatelessWidget {
  const WdsProgressBar({
    super.key,
    this.value,
    this.label,
    this.minHeight = 6,
    this.color,
  }) : assert(value == null || (value >= 0 && value <= 1));

  final double? value;
  final String? label;
  final double minHeight;
  final Color? color;

  @override
  Widget build(BuildContext context) {
    final colors = WdsSemanticColors.of(context);
    return Semantics(
      label: label,
      value: value == null ? null : '${(value! * 100).round()}%',
      child: ClipRRect(
        borderRadius: BorderRadius.circular(WdsRadius.pill),
        child: LinearProgressIndicator(
          value: value,
          minHeight: minHeight,
          color: color ?? Theme.of(context).colorScheme.primary,
          backgroundColor: colors.surfaceSubtle,
        ),
      ),
    );
  }
}
