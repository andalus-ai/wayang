import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'package:wy_studio_core/providers/navigation_provider.dart';
import 'package:wds/wds.dart';

/// One place the "Go to" palette can jump to.
class GoToEntry {
  const GoToEntry(this.key, this.label, this.icon, {this.group = 'Navigate'});
  final String key;
  final String label;
  final IconData icon;
  final String group;
}

/// Entries whose label or group contains every query word (case-insensitive).
/// Label-prefix matches are ranked first; remaining matches retain source order.
List<GoToEntry> filterGoTo(List<GoToEntry> entries, String query) {
  final words = query
      .toLowerCase()
      .split(RegExp(r'\s+'))
      .where((w) => w.isNotEmpty)
      .toList();
  if (words.isEmpty) return entries;
  final hits = entries.where((entry) {
    final searchable = '${entry.label} ${entry.group}'.toLowerCase();
    return words.every(searchable.contains);
  }).toList();
  hits.sort((a, b) {
    final aPrefix = a.label.toLowerCase().startsWith(words.first) ? 0 : 1;
    final bPrefix = b.label.toLowerCase().startsWith(words.first) ? 0 : 1;
    return aPrefix.compareTo(bPrefix);
  });
  return hits;
}

/// Wraps the shell in the supported Go to keyboard shortcuts.
///
/// Keep both platform conventions available: Ctrl+K for Windows/Linux and
/// Cmd+K for macOS. The host remains responsible for opening the palette.
Widget withGoToShortcuts({
  required Widget child,
  required VoidCallback onOpen,
}) {
  void openUnlessEditing() {
    final focusedContext = FocusManager.instance.primaryFocus?.context;
    final isEditingText = focusedContext != null &&
        (focusedContext.widget is EditableText ||
            focusedContext.findAncestorWidgetOfExactType<EditableText>() !=
                null);
    if (!isEditingText) onOpen();
  }

  return CallbackShortcuts(
    bindings: {
      const SingleActivator(LogicalKeyboardKey.keyK, control: true):
          openUnlessEditing,
      const SingleActivator(LogicalKeyboardKey.keyK, meta: true):
          openUnlessEditing,
    },
    child: child,
  );
}

/// Opens the shared WDS command palette for application navigation.
Future<void> showGoTo(
    BuildContext context, WidgetRef ref, List<GoToEntry> entries) async {
  await showWdsCommandPalette<void>(
    context: context,
    title: 'Go to',
    hintText: 'Search destinations and groups',
    items: [
      for (final entry in entries)
        WdsCommandItem(
          id: entry.key,
          label: entry.label,
          icon: entry.icon,
          group: entry.group,
        ),
    ],
    onSelected: (item) {
      ref.read(selectedNavKeyProvider.notifier).state = item.id;
    },
  );
}
