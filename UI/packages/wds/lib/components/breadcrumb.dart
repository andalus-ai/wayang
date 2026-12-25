import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/tokens.dart';

/// A breadcrumb item. The final item is treated as the current page.
@immutable
class WdsBreadcrumbItem {
  const WdsBreadcrumbItem({required this.label, this.onTap});
  final String label;
  final VoidCallback? onTap;
}

/// Compact breadcrumb trail with overflow handled by the available width.
class WdsBreadcrumbs extends StatelessWidget {
  const WdsBreadcrumbs({
    super.key,
    required this.items,
    this.separator = Icons.chevron_right_rounded,
  });
  final List<WdsBreadcrumbItem> items;
  final IconData separator;

  @override
  Widget build(BuildContext context) {
    if (items.isEmpty) return const SizedBox.shrink();
    final theme = Theme.of(context);
    return Wrap(
      crossAxisAlignment: WrapCrossAlignment.center,
      spacing: WdsSpacing.xs,
      runSpacing: WdsSpacing.xs,
      children: [
        for (var index = 0; index < items.length; index++) ...[
          if (index > 0)
            Icon(
              separator,
              size: 15,
              color: theme.colorScheme.onSurfaceVariant,
            ),
          if (index == items.length - 1)
            Text(
              items[index].label,
              style: theme.textTheme.labelMedium?.copyWith(
                color: theme.colorScheme.onSurface,
                fontWeight: FontWeight.w700,
              ),
            )
          else
            TextButton(
              onPressed: items[index].onTap,
              style: TextButton.styleFrom(
                visualDensity: VisualDensity.compact,
                padding: const EdgeInsets.symmetric(horizontal: WdsSpacing.xs),
                minimumSize: const Size(0, WdsControlSize.compact),
                tapTargetSize: MaterialTapTargetSize.shrinkWrap,
              ),
              child: Text(items[index].label),
            ),
        ],
      ],
    );
  }
}
