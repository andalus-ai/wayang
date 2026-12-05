import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/theme.dart';

import '../components/wds_surface.dart';

/// A soft, bordered surface with optional glow — the base "card" look used
/// throughout the studio (panels, inspector, dialogs).
class SurfacePanel extends StatelessWidget {
  const SurfacePanel({
    super.key,
    required this.child,
    this.padding = const EdgeInsets.all(16),
    this.color,
    this.borderColor,
    this.radius = AppRadius.lg,
  });

  final Widget child;
  final EdgeInsetsGeometry padding;
  final Color? color;
  final Color? borderColor;
  final double radius;

  @override
  Widget build(BuildContext context) {
    return WdsSurface(
      padding: padding,
      color: color,
      borderColor: borderColor,
      radius: radius,
      child: child,
    );
  }
}
