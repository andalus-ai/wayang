import 'package:material_ui/material_ui.dart';
import 'package:wds/wds.dart';

/// Compatibility facade for older Studio feature imports.
///
/// New code should import the corresponding WDS component directly.
class EmptyState extends StatelessWidget {
  const EmptyState({
    super.key,
    required this.icon,
    required this.title,
    required this.message,
    this.action,
  });

  final IconData icon;
  final String title;
  final String message;
  final Widget? action;

  @override
  Widget build(BuildContext context) => WdsEmptyState(
        icon: icon,
        title: title,
        description: message,
        action: action,
      );
}

/// Compatibility facade retaining the optional branded icon slot.
class ScreenHeader extends StatelessWidget {
  const ScreenHeader({
    super.key,
    required this.title,
    this.subtitle,
    this.actions = const [],
    this.icon,
  });

  final String title;
  final String? subtitle;
  final List<Widget> actions;
  final IconData? icon;

  @override
  Widget build(BuildContext context) {
    final header = WdsSectionHeader(
      title: title,
      description: subtitle,
      actions: actions,
    );
    if (icon == null) return header;
    final theme = Theme.of(context);
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        DecoratedBox(
          decoration: BoxDecoration(
            color: theme.colorScheme.primaryContainer,
            borderRadius: BorderRadius.circular(12),
          ),
          child: Padding(
            padding: const EdgeInsets.all(10),
            child: Icon(icon, color: theme.colorScheme.onPrimaryContainer, size: 20),
          ),
        ),
        const SizedBox(width: 14),
        Expanded(child: header),
      ],
    );
  }
}

/// Compatibility facade retaining the string value and monospace option.
class KeyValueRow extends StatelessWidget {
  const KeyValueRow({
    super.key,
    required this.label,
    required this.value,
    this.mono = false,
  });

  final String label;
  final String value;
  final bool mono;

  @override
  Widget build(BuildContext context) => Padding(
        padding: const EdgeInsets.symmetric(vertical: 5),
        child: WdsPropertyRow(
          label: label,
          value: Text(
            value,
            style: Theme.of(context).textTheme.bodyMedium?.copyWith(
                  fontFamily: mono ? 'monospace' : null,
                  fontSize: mono ? 12.5 : 13,
                ),
          ),
          valueAlignment: CrossAxisAlignment.start,
        ),
      );
}

/// Compatibility facade for the former panel wrapper.
class SurfacePanel extends StatelessWidget {
  const SurfacePanel({
    super.key,
    required this.child,
    this.padding = const EdgeInsets.all(16),
  });

  final Widget child;
  final EdgeInsetsGeometry padding;

  @override
  Widget build(BuildContext context) => WdsSurface(
        padding: padding,
        child: child,
      );
}

/// Compatibility facade for the former search field wrapper.
class AppSearchField extends StatelessWidget {
  const AppSearchField({
    super.key,
    required this.hint,
    this.controller,
    this.onChanged,
    this.autofocus = false,
  });

  final String hint;
  final TextEditingController? controller;
  final ValueChanged<String>? onChanged;
  final bool autofocus;

  @override
  Widget build(BuildContext context) => WdsSearchField(
        hint: hint,
        controller: controller,
        onChanged: onChanged,
        autofocus: autofocus,
      );
}
