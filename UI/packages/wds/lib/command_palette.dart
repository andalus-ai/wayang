import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:wy_core/theme/tokens.dart';

/// A command offered by a host application to the WDS command palette.
@immutable
class WdsCommandItem {
  const WdsCommandItem({
    required this.id,
    required this.label,
    required this.icon,
    this.description,
    this.keywords = const [],
    this.group,
    this.enabled = true,
  });

  final String id;
  final String label;
  final IconData icon;
  final String? description;
  final List<String> keywords;
  final String? group;
  final bool enabled;
}

/// Token-based filtering for command palette entries.
///
/// Every query token must match the label, description, group or one of the
/// supplied keywords. Results retain source order to avoid surprising jumps.
List<WdsCommandItem> filterWdsCommands(
  List<WdsCommandItem> items,
  String query,
) {
  final tokens = query
      .toLowerCase()
      .trim()
      .split(RegExp(r'\s+'))
      .where((token) => token.isNotEmpty)
      .toList();
  if (tokens.isEmpty) return items;
  return items.where((item) {
    final haystack = [
      item.label,
      item.description ?? '',
      item.group ?? '',
      ...item.keywords,
    ].join(' ').toLowerCase();
    return tokens.every(haystack.contains);
  }).toList();
}

/// Searchable, accessible command list. Execution remains owned by the host.
class WdsCommandPalette extends StatefulWidget {
  const WdsCommandPalette({
    super.key,
    required this.items,
    required this.onSelected,
    this.hintText = 'Search commands and destinations',
    this.emptyTitle = 'No matching commands',
    this.emptyDescription = 'Try another search term.',
    this.autofocus = true,
    this.maxResultsHeight = 360,
    this.onDismiss,
  });

  final List<WdsCommandItem> items;
  final ValueChanged<WdsCommandItem> onSelected;
  final String hintText;
  final String emptyTitle;
  final String emptyDescription;
  final bool autofocus;
  final double maxResultsHeight;
  final VoidCallback? onDismiss;

  @override
  State<WdsCommandPalette> createState() => _WdsCommandPaletteState();
}

class _WdsCommandPaletteState extends State<WdsCommandPalette> {
  String _query = '';
  String? _selectedId;
  List<WdsCommandItem> _enabledResults = const [];
  late final FocusNode _searchFocusNode =
      FocusNode(onKeyEvent: _handleKeyEvent);

  List<WdsCommandItem> _enabled(List<WdsCommandItem> items) =>
      items.where((item) => item.enabled).toList();

  void _updateQuery(String value) {
    setState(() {
      _query = value;
      _selectedId = null;
    });
  }

  void _select(WdsCommandItem item) {
    if (item.enabled) widget.onSelected(item);
  }

  KeyEventResult _handleKeyEvent(
    FocusNode node,
    KeyEvent event,
  ) {
    final enabledItems = _enabledResults;
    if (event is! KeyDownEvent && event is! KeyRepeatEvent) {
      return KeyEventResult.ignored;
    }

    if (event.logicalKey == LogicalKeyboardKey.escape) {
      widget.onDismiss?.call();
      return widget.onDismiss == null
          ? KeyEventResult.ignored
          : KeyEventResult.handled;
    }

    if (enabledItems.isEmpty) return KeyEventResult.ignored;

    final currentIndex = _selectedId == null
        ? (enabledItems.isEmpty ? -1 : 0)
        : enabledItems.indexWhere((item) => item.id == _selectedId);
    if (event.logicalKey == LogicalKeyboardKey.arrowDown) {
      final nextIndex = currentIndex < 0
          ? 0
          : (currentIndex + 1).clamp(0, enabledItems.length - 1).toInt();
      setState(() => _selectedId = enabledItems[nextIndex].id);
      return KeyEventResult.handled;
    }
    if (event.logicalKey == LogicalKeyboardKey.arrowUp) {
      final nextIndex = currentIndex < 0
          ? enabledItems.length - 1
          : (currentIndex - 1).clamp(0, enabledItems.length - 1).toInt();
      setState(() => _selectedId = enabledItems[nextIndex].id);
      return KeyEventResult.handled;
    }
    if (event.logicalKey == LogicalKeyboardKey.enter) {
      final selected = enabledItems.firstWhere(
        (item) => item.id == _selectedId,
        orElse: () => enabledItems.first,
      );
      _select(selected);
      return KeyEventResult.handled;
    }
    return KeyEventResult.ignored;
  }

  @override
  void dispose() {
    _searchFocusNode.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final results = filterWdsCommands(widget.items, _query);
    final enabledItems = _enabled(results);
    _enabledResults = enabledItems;
    if (_selectedId != null &&
        !enabledItems.any((item) => item.id == _selectedId)) {
      _selectedId = null;
    }
    final selectedId = _selectedId ??
        (enabledItems.isEmpty ? null : enabledItems.first.id);
    final grouped = <String, List<WdsCommandItem>>{};
    for (final item in results) {
      grouped.putIfAbsent(item.group ?? '', () => []).add(item);
    }

    return SizedBox(
        width: 520,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            TextField(
              focusNode: _searchFocusNode,
              autofocus: widget.autofocus,
              onChanged: _updateQuery,
              onSubmitted: (_) {
                if (enabledItems.isNotEmpty) {
                  final selected = enabledItems.firstWhere(
                    (item) => item.id == selectedId,
                    orElse: () => enabledItems.first,
                  );
                  _select(selected);
                }
              },
              decoration: InputDecoration(
                hintText: widget.hintText,
                prefixIcon: const Icon(Icons.search_rounded),
                suffixIcon: const Padding(
                  padding: EdgeInsets.all(WdsSpacing.md),
                  child: Text(
                    'ESC',
                    style: TextStyle(fontSize: 10, fontWeight: FontWeight.w700),
                  ),
                ),
                border: const OutlineInputBorder(),
              ),
            ),
            const SizedBox(height: WdsSpacing.sm),
            if (results.isEmpty)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: WdsSpacing.xl),
                child: Column(
                  children: [
                    Icon(
                      Icons.search_off_rounded,
                      size: 26,
                      color: theme.colorScheme.onSurfaceVariant,
                    ),
                    const SizedBox(height: WdsSpacing.sm),
                    Text(widget.emptyTitle, style: theme.textTheme.titleSmall),
                    const SizedBox(height: WdsSpacing.xs),
                    Text(
                      widget.emptyDescription,
                      style: theme.textTheme.bodySmall,
                    ),
                  ],
                ),
              )
            else
              ConstrainedBox(
                constraints: BoxConstraints(maxHeight: widget.maxResultsHeight),
                child: ListView(
                  shrinkWrap: true,
                  children: [
                    for (final entry in grouped.entries) ...[
                      if (entry.key.isNotEmpty)
                        Padding(
                          padding: const EdgeInsets.fromLTRB(
                            WdsSpacing.md,
                            WdsSpacing.md,
                            WdsSpacing.md,
                            WdsSpacing.xs,
                          ),
                          child: Text(
                            entry.key.toUpperCase(),
                            style: theme.textTheme.labelSmall?.copyWith(
                              color: theme.colorScheme.onSurfaceVariant,
                              letterSpacing: 1,
                              fontWeight: FontWeight.w800,
                            ),
                          ),
                        ),
                      for (final item in entry.value)
                        Semantics(
                          button: true,
                          enabled: item.enabled,
                          selected: item.enabled && item.id == selectedId,
                          liveRegion: item.enabled && item.id == selectedId,
                          label: item.description == null
                              ? item.label
                              : '${item.label}, ${item.description}',
                          child: ListTile(
                            dense: true,
                            enabled: item.enabled,
                            selected: item.enabled && item.id == selectedId,
                            leading: Icon(item.icon, size: 19),
                            title: Text(item.label),
                            subtitle: item.description == null
                                ? null
                                : Text(item.description!),
                            onTap: item.enabled ? () => _select(item) : null,
                          ),
                        ),
                    ],
                  ],
                ),
              ),
          ],
        ),
      );
  }
}

/// Standard modal presentation for a command palette.
Future<T?> showWdsCommandPalette<T>({
  required BuildContext context,
  required List<WdsCommandItem> items,
  required ValueChanged<WdsCommandItem> onSelected,
  String title = 'Quick actions',
  String hintText = 'Search commands and destinations',
}) {
  return showDialog<T>(
    context: context,
    builder: (dialogContext) => AlertDialog(
      title: Text(title),
      content: WdsCommandPalette(
        items: items,
        hintText: hintText,
        onSelected: (item) {
          onSelected(item);
          Navigator.of(dialogContext).pop();
        },
        onDismiss: () => Navigator.of(dialogContext).maybePop(),
      ),
    ),
  );
}
