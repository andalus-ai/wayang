import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/semantic_colors.dart';
import 'package:wy_core/theme/tokens.dart';

/// A static, decorative placeholder for predictable page and card layouts.
class WdsSkeleton extends StatelessWidget {
  const WdsSkeleton({
    super.key,
    this.width,
    this.height = 16,
    this.radius = WdsRadius.sm,
  });

  final double? width;
  final double height;
  final double radius;

  @override
  Widget build(BuildContext context) {
    final colors = WdsSemanticColors.of(context);
    return ExcludeSemantics(
      child: Container(
        width: width,
        height: height,
        decoration: BoxDecoration(
          color: colors.surfaceSubtle,
          borderRadius: BorderRadius.circular(radius),
        ),
      ),
    );
  }
}
