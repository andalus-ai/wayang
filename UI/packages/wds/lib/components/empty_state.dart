import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/tokens.dart';

/// Consistent empty state for catalog, list and dashboard screens.
class WdsEmptyState extends StatelessWidget {
  const WdsEmptyState({
    super.key,
    required this.icon,
    required this.title,
    this.description,
    this.action,
  });
  final IconData icon;
  final String title;
  final String? description;
  final Widget? action;
  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final content = Center(
      child: Padding(
        padding: const EdgeInsets.all(WdsSpacing.xxxl),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            DecoratedBox(
              decoration: BoxDecoration(
                color: theme.colorScheme.primary.withValues(alpha: 0.10),
                shape: BoxShape.circle,
              ),
              child: Padding(
                padding: const EdgeInsets.all(WdsSpacing.lg),
                child: Icon(icon, size: 28, color: theme.colorScheme.primary),
              ),
            ),
            const SizedBox(height: WdsSpacing.lg),
            Text(
              title,
              style: theme.textTheme.titleMedium,
              textAlign: TextAlign.center,
            ),
            if (description != null) ...[
              const SizedBox(height: WdsSpacing.xs),
              ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 420),
                child: Text(
                  description!,
                  style: theme.textTheme.bodySmall,
                  textAlign: TextAlign.center,
                ),
              ),
            ],
            if (action != null) ...[
              const SizedBox(height: WdsSpacing.lg),
              action!,
            ],
          ],
        ),
      ),
    );
    // In a bounded area that is too short (a small window, an action button) the empty state scrolls instead of overflowing; in an
    // unbounded one (inside a list) it is laid out as it is.
    return LayoutBuilder(
      builder: (context, box) => box.hasBoundedHeight
          ? SingleChildScrollView(
              child: ConstrainedBox(
                constraints: BoxConstraints(minHeight: box.maxHeight),
                child: content,
              ),
            )
          : content,
    );
  }
}
