import 'package:material_ui/material_ui.dart';

import 'wds_search.dart';

/// Compact search field used in catalog/list panels.
class AppSearchField extends StatelessWidget {
  const AppSearchField({
    super.key,
    required this.hint,
    this.onChanged,
    this.controller,
  });

  final String hint;
  final ValueChanged<String>? onChanged;
  final TextEditingController? controller;

  @override
  Widget build(BuildContext context) {
    return WdsSearchField(
      hint: hint,
      controller: controller,
      onChanged: onChanged,
    );
  }
}
