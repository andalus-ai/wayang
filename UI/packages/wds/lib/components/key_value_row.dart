import 'package:material_ui/material_ui.dart';

import '../inspector.dart';

/// A small labeled key/value row used in inspector & detail panels.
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
