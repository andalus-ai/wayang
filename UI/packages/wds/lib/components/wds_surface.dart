import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/theme.dart';
import 'package:wy_core/theme/tokens.dart';

/// A consistent bordered surface for cards, panels and inspector sections.
class WdsSurface extends StatelessWidget {
  const WdsSurface({
    super.key,
    required this.child,
    this.padding = const EdgeInsets.all(WdsSpacing.lg),
    this.color,
    this.borderColor,
    this.radius = WdsRadius.lg,
    this.onTap,
  });
  final Widget child;
  final EdgeInsetsGeometry padding;
  final Color? color, borderColor;
  final double radius;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final isDark = Theme.of(context).brightness == Brightness.dark;
    final shape = RoundedRectangleBorder(
      borderRadius: BorderRadius.circular(radius),
      side: BorderSide(
        color:
            borderColor ??
            (isDark ? AppColors.darkBorder : AppColors.lightBorder),
      ),
    );

    // Keep the surface itself as the Material ancestor for interactive descendants
    // such as ListTile. A decorated Container between Material and ListTile hides
    // ink effects and triggers Flutter's ListTile visibility assertion.
    return Material(
      color:
          color ?? (isDark ? AppColors.darkSurfaceAlt : AppColors.lightSurface),
      shape: shape,
      clipBehavior: Clip.antiAlias,
      child: onTap == null
          ? Padding(padding: padding, child: child)
          : InkWell(
              onTap: onTap,
              customBorder: shape,
              child: Padding(padding: padding, child: child),
            ),
    );
  }
}
