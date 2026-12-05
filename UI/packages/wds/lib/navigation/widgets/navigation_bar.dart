import 'package:material_ui/material_ui.dart';

import '../models/navigation_item.dart';

/// Compact bottom navigation for the small set of destinations chosen by the
/// host application. The host decides which items are visible.
class WdsCompactNavigationBar extends StatelessWidget {
  const WdsCompactNavigationBar({
    super.key,
    required this.items,
    required this.selectedKey,
    required this.onSelected,
  });

  final List<WdsNavigationItem> items;
  final String selectedKey;
  final ValueChanged<String> onSelected;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final activeIndex = items.indexWhere((item) => item.key == selectedKey);
    if (items.isEmpty) return const SizedBox.shrink();
    return NavigationBar(
      backgroundColor: theme.colorScheme.surface,
      selectedIndex: activeIndex >= 0 ? activeIndex : 0,
      onDestinationSelected: (index) => onSelected(items[index].key),
      destinations: [
        for (final item in items)
          NavigationDestination(
            icon: Icon(item.icon, size: 20),
            label: item.label,
            tooltip: item.label,
          ),
      ],
    );
  }
}
