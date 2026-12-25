import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/tokens.dart';

import 'breadcrumb.dart';

/// Page-level heading composition shared by catalogs, settings and designers.
class WdsPageHeader extends StatelessWidget {
  const WdsPageHeader({
    super.key,
    required this.title,
    this.description,
    this.eyebrow,
    this.breadcrumbs = const [],
    this.actions = const [],
    this.trailing,
  });

  final String title;
  final String? description;
  final String? eyebrow;
  final List<WdsBreadcrumbItem> breadcrumbs;
  final List<Widget> actions;
  final Widget? trailing;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final heading = Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        if (eyebrow != null) ...[
          Text(
            eyebrow!.toUpperCase(),
            style: theme.textTheme.labelSmall?.copyWith(
              color: theme.colorScheme.primary,
              fontWeight: FontWeight.w800,
              letterSpacing: 1,
            ),
          ),
          const SizedBox(height: WdsSpacing.xs),
        ],
        Text(title, style: theme.textTheme.headlineMedium),
        if (description != null) ...[
          const SizedBox(height: WdsSpacing.xs),
          ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 760),
            child: Text(
              description!,
              style: theme.textTheme.bodyMedium?.copyWith(
                color: theme.colorScheme.onSurfaceVariant,
              ),
            ),
          ),
        ],
      ],
    );

    return LayoutBuilder(
      builder: (context, constraints) {
        final compact = constraints.maxWidth < 640;
        final titleRow = compact
            ? Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  heading,
                  if (trailing != null) ...[
                    const SizedBox(height: WdsSpacing.md),
                    trailing!,
                  ],
                ],
              )
            : Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Expanded(child: heading),
                  if (trailing != null) ...[
                    const SizedBox(width: WdsSpacing.lg),
                    trailing!,
                  ],
                ],
              );
        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            if (breadcrumbs.isNotEmpty) ...[
              WdsBreadcrumbs(items: breadcrumbs),
              const SizedBox(height: WdsSpacing.md),
            ],
            titleRow,
            if (actions.isNotEmpty) ...[
              const SizedBox(height: WdsSpacing.lg),
              Wrap(
                spacing: WdsSpacing.sm,
                runSpacing: WdsSpacing.sm,
                children: actions,
              ),
            ],
          ],
        );
      },
    );
  }
}
