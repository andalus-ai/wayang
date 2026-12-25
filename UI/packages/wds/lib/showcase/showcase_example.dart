import 'package:material_ui/material_ui.dart';

/// A single example in the WDS component catalog.
///
/// The preview is a normal Flutter widget. The host owns any state or domain
/// behavior used by that preview; the showcase only displays it.
@immutable
class WdsShowcaseExample {
  const WdsShowcaseExample({
    required this.title,
    required this.category,
    required this.description,
    required this.preview,
    required this.code,
    this.tags = const [],
  });

  final String title;
  final String category;
  final String description;
  final Widget preview;
  final String code;
  final List<String> tags;

  bool matches(String query) {
    final normalized = query.trim().toLowerCase();
    if (normalized.isEmpty) return true;
    return <String>[
      title,
      category,
      description,
      ...tags,
    ].any((value) => value.toLowerCase().contains(normalized));
  }
}
