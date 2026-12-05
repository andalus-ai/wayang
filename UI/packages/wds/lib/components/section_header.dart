import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/tokens.dart';

/// Shared page/section heading with optional supporting text and actions.
class WdsSectionHeader extends StatelessWidget {
  const WdsSectionHeader({
    super.key,
    required this.title,
    this.description,
    this.actions = const [],
    this.eyebrow,
  });
  final String title;
  final String? description, eyebrow;
  final List<Widget> actions;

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
              letterSpacing: 1,
              fontWeight: FontWeight.w700,
              color: theme.colorScheme.primary,
            ),
          ),
          const SizedBox(height: WdsSpacing.xs),
        ],
        Text(title, style: theme.textTheme.headlineSmall),
        if (description != null) ...[
          const SizedBox(height: WdsSpacing.xs),
          Text(description!, style: theme.textTheme.bodySmall),
        ],
      ],
    );
    if (actions.isEmpty) return heading;
    return LayoutBuilder(
      builder: (context, constraints) {
        final compact = constraints.maxWidth < 680;
        if (compact) {
          return Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              heading,
              const SizedBox(height: WdsSpacing.md),
              Wrap(
                spacing: WdsSpacing.sm,
                runSpacing: WdsSpacing.sm,
                children: actions,
              ),
            ],
          );
        }
        return Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Expanded(child: heading),
            const SizedBox(width: WdsSpacing.md),
            Flexible(
              child: Wrap(
                alignment: WrapAlignment.end,
                spacing: WdsSpacing.sm,
                runSpacing: WdsSpacing.sm,
                children: actions,
              ),
            ),
          ],
        );
      },
    );
  }
}
