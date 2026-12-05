import 'package:material_ui/material_ui.dart';

/// Icon-only action with an accessible tooltip.
class WdsIconButton extends StatelessWidget {
  const WdsIconButton({
    super.key,
    required this.icon,
    required this.tooltip,
    required this.onPressed,
    this.selected = false,
  });
  final IconData icon;
  final String tooltip;
  final VoidCallback? onPressed;
  final bool selected;
  @override
  Widget build(BuildContext context) => IconButton(
    tooltip: tooltip,
    onPressed: onPressed,
    isSelected: selected,
    icon: Icon(icon, semanticLabel: tooltip),
  );
}
