import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/tokens.dart';

/// Responsive action strip for a visual editor or workflow designer.
class WdsEditorToolbar extends StatelessWidget {
  const WdsEditorToolbar({
    super.key,
    this.leading,
    this.title,
    this.subtitle,
    this.center,
    this.actions = const [],
    this.dense = false,
  });

  final Widget? leading;
  final String? title;
  final String? subtitle;
  final Widget? center;
  final List<Widget> actions;
  final bool dense;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final identity = <Widget>[
      if (leading != null) leading!,
      if (title != null)
        Flexible(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                title!,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: theme.textTheme.titleSmall,
              ),
              if (subtitle != null)
                Text(
                  subtitle!,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: theme.textTheme.labelSmall?.copyWith(
                    color: theme.colorScheme.onSurfaceVariant,
                  ),
                ),
            ],
          ),
        ),
    ];

    return LayoutBuilder(
      builder: (context, constraints) {
        final compact = constraints.maxWidth < 720;
        final actionWidgets = Wrap(
          spacing: WdsSpacing.xs,
          runSpacing: WdsSpacing.xs,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: actions,
        );
        if (compact) {
          return Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                children: [
                  ...identity,
                  const Spacer(),
                  if (actions.isNotEmpty) actionWidgets,
                ],
              ),
              if (center != null) ...[
                SizedBox(height: dense ? WdsSpacing.xs : WdsSpacing.sm),
                center!,
              ],
            ],
          );
        }
        return Row(
          children: [
            ...identity,
            if (center != null) ...[
              const Spacer(),
              Flexible(child: center!),
              const Spacer(),
            ] else
              const Spacer(),
            actionWidgets,
          ],
        );
      },
    );
  }
}
