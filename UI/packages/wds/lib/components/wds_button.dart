import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/theme.dart';
import 'package:wy_core/theme/tokens.dart';

enum WdsButtonVariant { primary, secondary, tertiary, danger }

/// Standard action button with consistent sizing and semantic variants.
class WdsButton extends StatelessWidget {
  const WdsButton({
    super.key,
    required this.label,
    required this.onPressed,
    this.variant = WdsButtonVariant.primary,
    this.icon,
    this.size = WdsControlSize.regular,
    this.isLoading = false,
    this.expand = false,
  });
  final String label;
  final VoidCallback? onPressed;
  final WdsButtonVariant variant;
  final IconData? icon;
  final double size;
  final bool isLoading, expand;
  @override
  Widget build(BuildContext context) {
    final child = isLoading
        ? Semantics(
            label: label,
            child: const SizedBox(
              width: 16,
              height: 16,
              child: CircularProgressIndicator(strokeWidth: 2),
            ),
          )
        // Without an icon the label is the button's child itself, so it wraps inside the width the button is given (a header at a
        // narrow width or a large text scale) instead of running out of a Row.
        : icon == null
        ? Text(label, textAlign: TextAlign.center)
        : Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(icon, size: 16),
              const SizedBox(width: WdsSpacing.sm),
              Text(label),
            ],
          );
    final shape = RoundedRectangleBorder(
      borderRadius: BorderRadius.circular(WdsRadius.md),
    );
    final button = switch (variant) {
      WdsButtonVariant.primary => FilledButton(
        onPressed: isLoading ? null : onPressed,
        style: FilledButton.styleFrom(minimumSize: Size(0, size), shape: shape),
        child: child,
      ),
      WdsButtonVariant.secondary => OutlinedButton(
        onPressed: isLoading ? null : onPressed,
        style: OutlinedButton.styleFrom(
          minimumSize: Size(0, size),
          shape: shape,
        ),
        child: child,
      ),
      WdsButtonVariant.tertiary => TextButton(
        onPressed: isLoading ? null : onPressed,
        style: TextButton.styleFrom(minimumSize: Size(0, size), shape: shape),
        child: child,
      ),
      WdsButtonVariant.danger => FilledButton(
        onPressed: isLoading ? null : onPressed,
        style: FilledButton.styleFrom(
          minimumSize: Size(0, size),
          backgroundColor: AppColors.danger,
          foregroundColor: Colors.white,
          shape: shape,
        ),
        child: child,
      ),
    };
    return expand ? SizedBox(width: double.infinity, child: button) : button;
  }
}
