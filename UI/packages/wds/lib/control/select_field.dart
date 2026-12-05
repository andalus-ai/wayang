import 'package:material_ui/material_ui.dart';

import 'select_option.dart';

/// The selected value and changes are owned by the host feature.
class WdsSelectField<T> extends StatelessWidget {
  const WdsSelectField({
    super.key,
    required this.value,
    required this.options,
    required this.onChanged,
    this.label,
    this.hint,
    this.helperText,
    this.errorText,
    this.enabled = true,
  });

  final T? value;
  final List<WdsSelectOption<T>> options;
  final ValueChanged<T?>? onChanged;
  final String? label;
  final String? hint;
  final String? helperText;
  final String? errorText;
  final bool enabled;

  @override
  Widget build(BuildContext context) {
    return DropdownButtonFormField<T>(
      value: value,
      isExpanded: true,
      onChanged: enabled ? onChanged : null,
      items: [
        for (final option in options)
          DropdownMenuItem<T>(
            value: option.value,
            enabled: option.enabled,
            child: Text(option.label, overflow: TextOverflow.ellipsis),
          ),
      ],
      decoration: InputDecoration(
        labelText: label,
        hintText: hint,
        helperText: helperText,
        errorText: errorText,
      ),
    );
  }
}
