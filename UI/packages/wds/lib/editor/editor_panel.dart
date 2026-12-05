import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/tokens.dart';

/// A dockable-looking panel surface for canvas sidebars and bottom drawers.
/// Panel behavior (docking, resizing, persistence) remains host-owned.
class WdsEditorPanel extends StatelessWidget {
  const WdsEditorPanel({
    super.key,
    required this.child,
    this.title,
    this.description,
    this.leading,
    this.actions = const [],
    this.footer,
    this.padding = const EdgeInsets.all(WdsSpacing.md),
    this.width,
  });

  final Widget child;
  final String? title;
  final String? description;
  final Widget? leading;
  final List<Widget> actions;
  final Widget? footer;
  final EdgeInsetsGeometry padding;
  final double? width;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return SizedBox(
      width: width,
      child: Material(
        color: theme.colorScheme.surface,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (title != null)
              Padding(
                padding: padding,
                child: Row(
                  children: [
                    if (leading != null) ...[
                      leading!,
                      const SizedBox(width: WdsSpacing.sm),
                    ],
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(title!, style: theme.textTheme.titleSmall),
                          if (description != null)
                            Text(
                              description!,
                              style: theme.textTheme.bodySmall?.copyWith(
                                color: theme.colorScheme.onSurfaceVariant,
                              ),
                            ),
                        ],
                      ),
                    ),
                    ...actions,
                  ],
                ),
              ),
            if (title != null) const Divider(height: 1),
            Expanded(
              child: Padding(padding: padding, child: child),
            ),
            if (footer != null) ...[
              const Divider(height: 1),
              Padding(padding: padding, child: footer!),
            ],
          ],
        ),
      ),
    );
  }
}
