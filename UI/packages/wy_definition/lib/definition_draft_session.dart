import 'package:flutter/widgets.dart';

/// Immutable view of the exact draft text submitted to a server operation.
class DraftSnapshot {
  const DraftSnapshot({
    required this.definitionId,
    required this.text,
    required this.generation,
  });

  final String definitionId;
  final String text;
  final int generation;
}

/// Owns the editable definition text and its persisted baseline.
///
/// Authoring surfaces (guided form, visual editor and JSON editor) should share
/// this session's controller instead of keeping independent document copies.
class DefinitionDraftSession {
  DefinitionDraftSession() {
    controller.addListener(_onTextChanged);
  }

  final TextEditingController controller = TextEditingController();
  String? definitionId;
  int? revision;
  String _baseline = '';
  int _generation = 0;

  String get baseline => _baseline;
  int get generation => _generation;
  bool get isDirty =>
      definitionId != null && controller.text != _baseline;

  void _onTextChanged() {
    _generation++;
  }

  /// Loads a server document and establishes its persisted baseline.
  void load({
    required String id,
    required String text,
    required int? revision,
  }) {
    definitionId = id;
    this.revision = revision;
    controller.text = text;
    _baseline = text;
  }

  /// Starts a new, unsaved definition.
  void startNew({required String id, required String text}) {
    definitionId = id;
    revision = null;
    _baseline = '';
    controller.text = text;
  }

  /// Captures the exact text/revision identity for an async operation.
  DraftSnapshot snapshot() {
    final id = definitionId;
    if (id == null) {
      throw StateError('Cannot snapshot a draft without a definition id.');
    }
    return DraftSnapshot(
      definitionId: id,
      text: controller.text,
      generation: _generation,
    );
  }

  /// Acknowledges the saved snapshot, not whatever text is currently visible.
  ///
  /// If the user edited while the request was in flight, those newer edits
  /// remain dirty because the baseline is advanced only to [snapshot.text].
  bool markSaved(DraftSnapshot snapshot, {required int revision}) {
    if (definitionId != snapshot.definitionId) return false;
    _baseline = snapshot.text;
    this.revision = revision;
    return true;
  }

  /// Whether an async validation result still describes the visible draft.
  bool isCurrent(DraftSnapshot snapshot) =>
      definitionId == snapshot.definitionId &&
      controller.text == snapshot.text &&
      _generation == snapshot.generation;

  void dispose() {
    controller.removeListener(_onTextChanged);
    controller.dispose();
  }
}
