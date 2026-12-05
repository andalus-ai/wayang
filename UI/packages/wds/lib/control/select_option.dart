import 'package:material_ui/material_ui.dart';

/// An option displayed by [WdsSelectField].
@immutable
class WdsSelectOption<T> {
  const WdsSelectOption({
    required this.value,
    required this.label,
    this.enabled = true,
  });

  final T value;
  final String label;
  final bool enabled;
}
