import 'package:material_ui/material_ui.dart';

/// Compact search field inheriting the active theme's input treatment.
class WdsSearchField extends StatelessWidget {
  const WdsSearchField({
    super.key,
    required this.hint,
    this.onChanged,
    this.controller,
    this.autofocus = false,
  });
  final String hint;
  final ValueChanged<String>? onChanged;
  final TextEditingController? controller;
  final bool autofocus;
  @override
  Widget build(BuildContext context) => TextField(
    controller: controller,
    onChanged: onChanged,
    autofocus: autofocus,
    style: Theme.of(context).textTheme.bodyMedium,
    decoration: InputDecoration(
      hintText: hint,
      isDense: true,
      prefixIcon: const Icon(Icons.search_rounded, size: 18),
      prefixIconConstraints: const BoxConstraints(minWidth: 40),
    ),
  );
}
