import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/tokens.dart';

import '../models/node.dart';

/// A single input or output connector. The graph editor owns connection
/// gestures, validation, hit-testing and graph mutations.
class WdsNodePort extends StatelessWidget {
  const WdsNodePort({
    super.key,
    required this.port,
    required this.direction,
    this.onTap,
    this.compact = false,
  });

  final WdsNodePortData port;
  final WdsNodePortDirection direction;
  final VoidCallback? onTap;
  final bool compact;

  Color _portColor(ThemeData theme) => switch (port.kind) {
    WdsNodePortKind.data => theme.colorScheme.primary,
    WdsNodePortKind.control => theme.colorScheme.tertiary,
    WdsNodePortKind.event => theme.colorScheme.secondary,
  };

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final color = _portColor(theme);
    final marker = Container(
      width: compact ? 9 : 11,
      height: compact ? 9 : 11,
      decoration: BoxDecoration(
        color: port.isConnected ? color : theme.colorScheme.surface,
        shape: port.kind == WdsNodePortKind.event
            ? BoxShape.circle
            : BoxShape.rectangle,
        borderRadius: port.kind == WdsNodePortKind.event
            ? null
            : BorderRadius.circular(3),
        border: Border.all(
          color: port.enabled ? color : theme.disabledColor,
          width: 1.6,
        ),
      ),
    );
    final label = Flexible(
      child: Text(
        '${port.label}${port.isRequired ? ' *' : ''}',
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: theme.textTheme.labelSmall?.copyWith(
          color: port.enabled
              ? theme.colorScheme.onSurface
              : theme.disabledColor,
        ),
      ),
    );
    final children = direction == WdsNodePortDirection.input
        ? <Widget>[marker, const SizedBox(width: WdsSpacing.xs), label]
        : <Widget>[label, const SizedBox(width: WdsSpacing.xs), marker];
    final content = Row(
      mainAxisSize: MainAxisSize.min,
      mainAxisAlignment: direction == WdsNodePortDirection.input
          ? MainAxisAlignment.start
          : MainAxisAlignment.end,
      children: children,
    );
    final tooltip = port.description == null
        ? port.label
        : '${port.label}: ${port.description}';
    return Tooltip(
      message: tooltip,
      child: InkWell(
        onTap: port.enabled ? onTap : null,
        borderRadius: BorderRadius.circular(WdsRadius.sm),
        child: Padding(
          padding: EdgeInsets.symmetric(
            horizontal: WdsSpacing.xs,
            vertical: compact ? WdsSpacing.xxs : WdsSpacing.xs,
          ),
          child: content,
        ),
      ),
    );
  }
}
