import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/tokens.dart';

/// Responsive composition for search, filters and contextual list actions.
class WdsFilterToolbar extends StatelessWidget {
  const WdsFilterToolbar({
    super.key,
    this.search,
    this.filters = const [],
    this.actions = const [],
    this.searchWidth = 320,
  });

  final Widget? search;
  final List<Widget> filters;
  final List<Widget> actions;
  final double searchWidth;

  @override
  Widget build(BuildContext context) {
    final controls = <Widget>[
      if (search != null)
        ConstrainedBox(
          constraints: BoxConstraints(minWidth: 180, maxWidth: searchWidth),
          child: search!,
        ),
      ...filters,
    ];
    return LayoutBuilder(
      builder: (context, constraints) {
        final compact = constraints.maxWidth < 680;
        if (compact) {
          return Wrap(
            spacing: WdsSpacing.sm,
            runSpacing: WdsSpacing.sm,
            children: [
              ...controls,
              if (actions.isNotEmpty)
                SizedBox(
                  width: constraints.maxWidth,
                  child: Wrap(
                    spacing: WdsSpacing.sm,
                    runSpacing: WdsSpacing.sm,
                    children: actions,
                  ),
                ),
            ],
          );
        }
        return Row(
          children: [
            Expanded(
              child: Wrap(
                spacing: WdsSpacing.sm,
                runSpacing: WdsSpacing.sm,
                children: controls,
              ),
            ),
            if (actions.isNotEmpty) ...[
              const SizedBox(width: WdsSpacing.md),
              Wrap(
                alignment: WrapAlignment.end,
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
