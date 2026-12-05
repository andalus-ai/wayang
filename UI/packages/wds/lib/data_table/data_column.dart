import 'package:material_ui/material_ui.dart';

/// Describes one presentation column in [WdsDataTable].
///
/// Sorting is controlled by the host: [onSort] receives the column index and
/// the next ascending state, while the host supplies the updated rows.
class WdsDataColumn<T> {
  const WdsDataColumn({
    required this.label,
    required this.cellBuilder,
    this.numeric = false,
    this.sortable = false,
    this.tooltip,
  });

  final String label;
  final Widget Function(BuildContext context, T row) cellBuilder;
  final bool numeric;
  final bool sortable;
  final String? tooltip;
}
