import 'package:flutter/foundation.dart' show visibleForTesting;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/legacy.dart';
import 'package:wy_schema/wy_schema.dart';

import 'dmn.dart';
import 'dmn_repository.dart';
import 'provider/dmn_repository_provider.dart';

/// Stateful editing logic for one decision table, independent of Studio.
class DmnEditorState {
  const DmnEditorState({
    this.loading = true,
    this.table,
    this.dirty = false,
    this.saving = false,
    this.canUndo = false,
    this.canRedo = false,
    this.epoch = 0,
    this.report,
    this.publishedVersion,
    this.error,
  });
  final bool loading;
  final DmnDecisionTable? table;
  final bool dirty;
  final bool saving;
  final bool canUndo;
  final bool canRedo;

  /// Bumped by undo/redo so the grid's text fields (which only read their initial value) are rebuilt with the restored text.
  final int epoch;

  /// Last server-side validation of the table (null = not validated since the last edit).
  final ValidationReport? report;

  /// Set after a successful publish, until the next edit.
  final int? publishedVersion;
  final String? error;

  DmnEditorState copyWith({
    bool? loading,
    DmnDecisionTable? table,
    bool? dirty,
    bool? saving,
    bool? canUndo,
    bool? canRedo,
    int? epoch,
    ValidationReport? report,
    bool clearReport = false,
    int? publishedVersion,
    bool clearPublished = false,
    String? error,
    bool clearError = false,
  }) {
    return DmnEditorState(
      loading: loading ?? this.loading,
      table: table ?? this.table,
      dirty: dirty ?? this.dirty,
      saving: saving ?? this.saving,
      canUndo: canUndo ?? this.canUndo,
      canRedo: canRedo ?? this.canRedo,
      epoch: epoch ?? this.epoch,
      report: clearReport ? null : (report ?? this.report),
      publishedVersion: clearPublished
          ? null
          : (publishedVersion ?? this.publishedVersion),
      error: clearError ? null : (error ?? this.error),
    );
  }
}

/// Owns the currently-open decision table's edit buffer (so cell edits feel
/// instant) and flushes to the repository on save.
class DmnController extends StateNotifier<DmnEditorState> {
  DmnController(this._repo, String tableId, {DateTime Function()? now})
    : _now = now ?? DateTime.now,
      super(const DmnEditorState()) {
    if (tableId.isNotEmpty) _load(tableId);
  }

  final DmnRepositoryPort _repo;
  final DateTime Function() _now;

  /// Monotonically identifies the edit buffer version across async operations.
  int _revision = 0;

  static const _maxHistory = 100;
  static const _coalesceWindow = Duration(milliseconds: 1000);
  final List<DmnDecisionTable> _undo = [];
  final List<DmnDecisionTable> _redo = [];
  String? _lastKey;
  DateTime? _lastAt;

  /// Puts [table] in the editor without touching the server (tests only).
  @visibleForTesting
  void seed(DmnDecisionTable table) {
    _revision++;
    state = state.copyWith(loading: false, table: table, dirty: false);
  }

  Future<void> _load(String tableId) async {
    // A load may finish after the editor has already been seeded or otherwise
    // changed. Its response belongs to the initial revision only; never let it
    // replace a newer edit buffer or surface an obsolete load error.
    final revision = _revision;
    state = state.copyWith(loading: true, clearError: true);
    try {
      final table = await _repo.loadTable(tableId);
      if (_revision != revision) return;
      _undo.clear();
      _redo.clear();
      state = state.copyWith(
        loading: false,
        table: table,
        dirty: false,
        canUndo: false,
        canRedo: false,
      );
    } catch (e) {
      if (_revision != revision) return;
      state = state.copyWith(loading: false, error: '$e');
    }
  }

  /// Every edit goes through here so stale validation/publish state is dropped.
  ///
  /// Each edit is one undo step, except that typing into the same cell (same [coalesce] key) within a second is one step, so undo does not
  /// walk back letter by letter.
  void _edit(DmnDecisionTable next, {String? coalesce}) {
    _revision++;
    final before = state.table;
    final at = _now();
    final merge =
        coalesce != null &&
        coalesce == _lastKey &&
        _lastAt != null &&
        at.difference(_lastAt!) < _coalesceWindow;
    if (before != null && !merge) {
      _undo.add(before);
      if (_undo.length > _maxHistory) _undo.removeAt(0);
    }
    _redo.clear();
    _lastKey = coalesce;
    _lastAt = at;
    state = state.copyWith(
      table: next,
      dirty: true,
      clearReport: true,
      clearPublished: true,
      canUndo: _undo.isNotEmpty,
      canRedo: false,
    );
  }

  void undo() {
    final t = state.table;
    if (t == null || _undo.isEmpty) return;
    _revision++;
    _redo.add(t);
    _lastKey = null;
    state = state.copyWith(
      table: _undo.removeLast(),
      dirty: true,
      clearReport: true,
      clearPublished: true,
      canUndo: _undo.isNotEmpty,
      canRedo: true,
      epoch: state.epoch + 1,
    );
  }

  void redo() {
    final t = state.table;
    if (t == null || _redo.isEmpty) return;
    _revision++;
    _undo.add(t);
    _lastKey = null;
    state = state.copyWith(
      table: _redo.removeLast(),
      dirty: true,
      clearReport: true,
      clearPublished: true,
      canUndo: true,
      canRedo: _redo.isNotEmpty,
      epoch: state.epoch + 1,
    );
  }

  void setHitPolicy(DmnHitPolicy policy) {
    final t = state.table;
    if (t == null) return;
    _edit(t.copyWith(hitPolicy: policy));
  }

  void setCollectAggregator(String? aggregator) {
    final t = state.table;
    if (t == null) return;
    _edit(
      t.copyWith(
        collectAggregator: aggregator,
        clearAggregator: aggregator == null,
      ),
    );
  }

  void renameTable(String name) {
    final t = state.table;
    if (t == null) return;
    _edit(t.copyWith(name: name), coalesce: 'name');
  }

  void addInputColumn(String label) {
    final t = state.table;
    if (t == null) return;
    _edit(
      t.addInputColumn(
        DmnColumn(
          id: 'in_${DateTime.now().microsecondsSinceEpoch}',
          label: label,
        ),
      ),
    );
  }

  void addOutputColumn(String label) {
    final t = state.table;
    if (t == null) return;
    _edit(
      t.addOutputColumn(
        DmnColumn(
          id: 'out_${DateTime.now().microsecondsSinceEpoch}',
          label: label,
        ),
      ),
    );
  }

  void removeInputColumn(String columnId) {
    final t = state.table;
    if (t == null) return;
    _edit(t.removeInputColumn(columnId));
  }

  void removeOutputColumn(String columnId) {
    final t = state.table;
    if (t == null) return;
    _edit(t.removeOutputColumn(columnId));
  }

  void addRule() {
    final t = state.table;
    if (t == null) return;
    final rule = DmnRule(
      id: 'rule_${DateTime.now().microsecondsSinceEpoch}',
      inputEntries: List.filled(t.inputs.length, '-'),
      outputEntries: List.filled(t.outputs.length, ''),
    );
    _edit(t.addRule(rule));
  }

  void removeRule(String ruleId) {
    final t = state.table;
    if (t == null) return;
    _edit(t.removeRule(ruleId));
  }

  /// Appends [rules] (already shaped for this table) as one undo step.
  void appendRules(List<DmnRule> rules) {
    final t = state.table;
    if (t == null || rules.isEmpty) return;
    _edit(t.copyWith(rules: [...t.rules, ...rules]));
  }

  /// A fresh rule id, unique within the editor session.
  String newRuleId() => 'rule_${_now().microsecondsSinceEpoch}_${_idCounter++}';
  int _idCounter = 0;

  /// Copies a rule right below itself (new id, same entries).
  void duplicateRule(String ruleId) {
    final t = state.table;
    if (t == null) return;
    final i = t.rules.indexWhere((r) => r.id == ruleId);
    if (i < 0) return;
    final src = t.rules[i];
    final copy = DmnRule(
      id: 'rule_${_now().microsecondsSinceEpoch}',
      inputEntries: [...src.inputEntries],
      outputEntries: [...src.outputEntries],
      annotation: src.annotation,
    );
    _edit(
      t.copyWith(
        rules: [...t.rules.sublist(0, i + 1), copy, ...t.rules.sublist(i + 1)],
      ),
    );
  }

  /// Moves a rule up (-1) or down (+1). The order matters for hit policies such as first and rule order.
  void moveRule(String ruleId, int delta) {
    final t = state.table;
    if (t == null) return;
    final i = t.rules.indexWhere((r) => r.id == ruleId);
    final j = i + delta;
    if (i < 0 || j < 0 || j >= t.rules.length) return;
    final next = [...t.rules];
    final r = next.removeAt(i);
    next.insert(j, r);
    _edit(t.copyWith(rules: next));
  }

  void setInputEntry(String ruleId, int columnIndex, String value) {
    final t = state.table;
    if (t == null) return;
    final rule = t.rules.firstWhere((r) => r.id == ruleId);
    _edit(
      t.updateRule(rule.withInputEntry(columnIndex, value)),
      coalesce: 'in:$ruleId:$columnIndex',
    );
  }

  void setOutputEntry(String ruleId, int columnIndex, String value) {
    final t = state.table;
    if (t == null) return;
    final rule = t.rules.firstWhere((r) => r.id == ruleId);
    _edit(
      t.updateRule(rule.withOutputEntry(columnIndex, value)),
      coalesce: 'out:$ruleId:$columnIndex',
    );
  }

  void setRuleAnnotation(String ruleId, String annotation) {
    final t = state.table;
    if (t == null) return;
    final rule = t.rules.firstWhere((r) => r.id == ruleId);
    _edit(
      t.updateRule(rule.copyWith(annotation: annotation)),
      coalesce: 'note:$ruleId',
    );
  }

  Future<bool> save() async {
    final t = state.table;
    if (t == null || state.saving) return false;

    // Persist an immutable snapshot. Edits remain enabled while the request is
    // in flight, so its completion must not replace a newer editor revision.
    final revision = _revision;
    state = state.copyWith(saving: true, clearError: true);
    try {
      final saved = await _repo.saveTable(t);
      if (_revision == revision) {
        state = state.copyWith(
          saving: false,
          dirty: false,
          table: saved,
        );
      } else {
        // The persisted snapshot is older than the current draft. Keep the
        // newer table and its dirty flag so the user can save it next.
        state = state.copyWith(saving: false);
        return false;
      }
      return true;
    } catch (e) {
      if (_revision != revision) {
        // A failure from an older snapshot must not surface on a newer draft.
        state = state.copyWith(saving: false);
        return false;
      }
      state = state.copyWith(
        saving: false,
        error: e is DmnRepositoryException ? e.message : '$e',
      );
      return false;
    }
  }

  Future<void> validate() async {
    final t = state.table;
    if (t == null) return;
    final revision = _revision;
    try {
      final report = await _repo.validateTable(t);
      // A report describes the exact immutable snapshot sent to the server.
      // Never attach it to a draft that has changed in the meantime.
      if (_revision != revision) return;
      state = state.copyWith(report: report, clearError: true);
    } catch (e) {
      if (_revision != revision) return;
      state = state.copyWith(
        error: e is DmnRepositoryException ? e.message : '$e',
      );
    }
  }

  /// Validates a proposed table without changing the editor's current state.
  Future<ValidationReport> validateCandidate(DmnDecisionTable candidate) =>
      _repo.validateTable(candidate);

  /// Saves the edit buffer, then freezes it as the next immutable version.
  Future<void> publish() async {
    if (state.saving || !await save())
      return; // a second click while a save/publish is running does nothing
    // Save may have yielded while the user continued editing. It returns
    // false for a stale snapshot; capture the revision only after it succeeds.
    final table = state.table;
    if (table == null) return;
    final revision = _revision;
    state = state.copyWith(
      saving: true,
    ); // keeps Save and Publish disabled (spinner on) until the server answers
    try {
      final version = await _repo.publishTable(table.id);
      if (_revision != revision) {
        // The server published the earlier revision; the current draft remains
        // unpublished and dirty.
        state = state.copyWith(saving: false);
        return;
      }
      state = state.copyWith(
        saving: false,
        publishedVersion: version,
        clearError: true,
      );
    } catch (e) {
      state = state.copyWith(
        saving: false,
        error: _revision == revision
            ? (e is DmnRepositoryException ? e.message : '$e')
            : state.error,
      );
    }
  }
}

final dmnControllerProvider = StateNotifierProvider.autoDispose
    .family<DmnController, DmnEditorState, String>((ref, tableId) {
      final repo = ref.watch(dmnRepositoryPortProvider);
      return DmnController(repo, tableId);
    });
