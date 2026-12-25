import 'package:flutter/widget_previews.dart';
import 'package:material_ui/material_ui.dart';

/// A compact checkbox row with a consistent label and supporting description.
class WdsCheckboxField extends StatelessWidget {
  const WdsCheckboxField({
    super.key,
    required this.value,
    required this.onChanged,
    required this.title,
    this.subtitle,
    this.enabled = true,
    this.controlAffinity = ListTileControlAffinity.leading,
  });

  final bool value;
  final ValueChanged<bool?>? onChanged;
  final String title;
  final String? subtitle;
  final bool enabled;
  final ListTileControlAffinity controlAffinity;

  @override
  Widget build(BuildContext context) {
    return CheckboxListTile(
      value: value,
      onChanged: enabled ? onChanged : null,
      title: Text(title),
      subtitle: subtitle == null ? null : Text(subtitle!),
      controlAffinity: controlAffinity,
      contentPadding: EdgeInsets.zero,
      dense: true,
    );
  }

  @Preview(name: 'Checkbox field')
  static Widget preview() {
    var value = true;
    return StatefulBuilder(
      builder: (context, setState) {
        return WdsCheckboxField(
          value: value,
          onChanged: (next) => setState(() => value = next ?? false),
          title: 'Enable notifications',
          subtitle: 'Receive updates when a workflow run completes.',
        );
      },
    );
  }
}
