import 'dart:async';
import 'dart:convert';

import 'package:flutter_riverpod/legacy.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_core/wy_core.dart';
import 'package:wy_core/core/utils.dart';

import '../auto_layout.dart';
import '../bpmn.dart';
import '../bpmn_repository.dart';
import '../models/bpmn_clip.dart';
import '../models/editor_state.dart';
import '../selection.dart';

class BpmnController extends StateNotifier<BpmnEditorState> {
  BpmnController(this._repo, this._diagramId)
    : super(BpmnEditorState(loading: _diagramId.isNotEmpty)) {
    if (_diagramId.isNotEmpty) _load();
  }

  final BpmnRepositoryPort _repo;
  final String _diagramId;

  final List<BpmnDiagram> _undoStack = [];
  final List<BpmnDiagram> _redoStack = [];

  int _validationGeneration = 0;
  int _saveGeneration = 0;
  bool _disposed = false;
  BpmnDiagram? _noteDragBefore;
  BpmnDiagram? _nodeDragBefore;
  String _savedContentKey = _contentKey(BpmnDiagram.empty);
  String? _publishedContentKey;
  int? _publishedVersion;

  @override
  void dispose() {
    _disposed = true;
    _validationGeneration++;
    _saveGeneration++;
    super.dispose();
  }

  Future<void> _load() async {
    state = state.copyWith(loading: true, clearError: true);
    try {
      final diagram = await _repo.loadDiagram(_diagramId);
      if (_disposed) return;
      _savedContentKey = _contentKey(diagram);
      state = state.copyWith(loading: false, diagram: diagram, dirty: false);
      unawaited(validate());
    } catch (e) {
      if (_disposed) return;
      state = state.copyWith(
        loading: false,
        errorMessage: 'Cannot open process: ${_message(e)}',
      );
    }
  }

  static String _message(Object e) =>
      e is BpmnRepositoryException ? e.message : '$e';

  /// Stable content identity for persistence comparisons. Server revision is
  /// deliberately excluded: it describes concurrency, not diagram content.
  static String _contentKey(BpmnDiagram diagram) => jsonEncode({
    'id': diagram.id,
    'name': diagram.name,
    'projectId': diagram.projectId,
    'mcp': _normalizeJson(diagram.mcp),
    'lanes': [
      for (final lane in diagram.lanes)
        {'id': lane.id, 'name': lane.name, 'order': lane.order, 'height': lane.height},
    ],
    'nodes': [
      for (final node in diagram.nodeList)
        {
          'id': node.id, 'type': node.type.wireName, 'x': node.x, 'y': node.y,
          'label': node.label, 'laneId': node.laneId,
          'properties': _normalizeJson(node.properties),
        },
    ],
    'flows': [
      for (final flow in diagram.flowList)
        {
          'id': flow.id, 'from': flow.from, 'to': flow.to, 'label': flow.label,
          'condition': flow.condition, 'isDefault': flow.isDefault,
        },
    ],
    'notes': [
      for (final note in diagram.noteList)
        {'id': note.id, 'x': note.x, 'y': note.y, 'text': note.text},
    ],
  });

  static Object? _normalizeJson(Object? value) {
    if (value is Map) {
      final keys = value.keys.map((key) => key.toString()).toList()..sort();
      return {for (final key in keys) key: _normalizeJson(value[key])};
    }
    if (value is List) return value.map(_normalizeJson).toList();
    return value;
  }

  void _syncPersistenceState(BpmnDiagram diagram) {
    final contentKey = _contentKey(diagram);
    final publishedMatches =
        _publishedContentKey != null && contentKey == _publishedContentKey;
    state = state.copyWith(
      dirty: contentKey != _savedContentKey,
      publishedVersion: publishedMatches ? _publishedVersion : null,
      clearPublished: !publishedMatches,
    );
  }

  void _checkpoint() {
    _undoStack.add(state.diagram);
    if (_undoStack.length > 100) _undoStack.removeAt(0);
    _redoStack.clear();
    state = state.copyWith(
      canUndo: true,
      canRedo: false,
      dirty: true,
      clearPublished: true,
    );
  }

  void selectNode(String id) => state = state.copyWith(
    selectedNodeId: id,
    selectedNodeIds: {id},
    clearSelectedFlow: true,
  );

  /// Replaces the selection with [ids] (only ids that exist). One id behaves like [selectNode]; none clears the node selection.
  void selectNodes(Iterable<String> ids) {
    final valid = {
      for (final id in ids)
        if (state.diagram.node(id) != null) id,
    };
    if (valid.isEmpty) {
      state = state.copyWith(clearSelectedNode: true);
    } else {
      state = state.copyWith(
        selectedNodeId: valid.length == 1 ? valid.first : null,
        clearPrimary: valid.length > 1,
        selectedNodeIds: valid,
        clearSelectedFlow: true,
      );
    }
  }

  /// Adds [id] to the selection, or removes it when already selected (shift/ctrl-click).
  void toggleNode(String id) {
    final next = {...state.selectedNodeIds};
    if (!next.remove(id)) next.add(id);
    selectNodes(next);
  }

  void selectAllNodes() => selectNodes(state.diagram.nodeList.map((n) => n.id));
  void selectFlow(String id) =>
      state = state.copyWith(selectedFlowId: id, clearSelectedNode: true);
  void clearSelection() =>
      state = state.copyWith(clearSelectedNode: true, clearSelectedFlow: true);

  String addNode(BpmnElementType type, double x, double y, {String? laneId}) {
    _checkpoint();
    final id = IdGen.next('bn');
    final node = BpmnNode(
      id: id,
      type: type,
      x: x,
      y: y,
      label: type.label,
      laneId: laneId,
    );
    state = state.copyWith(diagram: state.diagram.addNode(node));
    selectNode(id);
    unawaited(validate());
    return id;
  }

  void removeSelected() {
    if (state.selectedNodeIds.length > 1) {
      _checkpoint();
      var d = state.diagram;
      for (final id in state.selectedNodeIds) {
        d = d.removeNode(id);
      }
      state = state.copyWith(diagram: d);
      clearSelection();
      unawaited(validate());
    } else if (state.selectedNodeId != null) {
      _checkpoint();
      state = state.copyWith(
        diagram: state.diagram.removeNode(state.selectedNodeId!),
      );
      clearSelection();
      unawaited(validate());
    } else if (state.selectedFlowId != null) {
      _checkpoint();
      state = state.copyWith(
        diagram: state.diagram.disconnect(state.selectedFlowId!),
      );
      clearSelection();
      unawaited(validate());
    }
  }

  /// Copies the selected nodes (and the flows that run between two of them) 40px down and right, and selects the copies. One undo step.
  void duplicateSelected() {
    final ids = state.selectedNodeIds;
    if (ids.isEmpty) return;
    _checkpoint();
    var d = state.diagram;
    final map = <String, String>{};
    for (final id in ids) {
      final n = state.diagram.node(id);
      if (n == null) continue;
      final copyId = IdGen.next('bn');
      map[id] = copyId;
      d = d.addNode(
        BpmnNode(
          id: copyId,
          type: n.type,
          x: n.x + 40,
          y: n.y + 40,
          label: n.label,
          laneId: n.laneId,
          properties: n.properties,
        ),
      );
    }
    for (final f in state.diagram.flowList) {
      final a = map[f.from], b = map[f.to];
      if (a != null && b != null) {
        d = d.connect(
          BpmnFlow(
            id: IdGen.next('bf'),
            from: a,
            to: b,
            label: f.label,
            condition: f.condition,
            isDefault: f.isDefault,
          ),
        );
      }
    }
    state = state.copyWith(diagram: d);
    selectNodes(map.values);
    unawaited(validate());
  }

  /// Tidies the diagram into left-to-right columns: the selection when two or more nodes are selected, else every node. One undo step.
  void autoLayout() {
    final sel = state.selectedNodeIds;
    final positions = layeredLayout(
      state.diagram,
      only: sel.length > 1 ? sel : null,
    );
    if (positions.isEmpty) return;
    _checkpoint();
    var d = state.diagram;
    for (final e in positions.entries) {
      d = d.moveNode(e.key, e.value.dx, e.value.dy);
    }
    state = state.copyWith(diagram: d);
  }

  /// The selected nodes and the flows between two of them, or null when nothing is selected.
  BpmnClip? copySelection() {
    final ids = state.selectedNodeIds;
    final nodes = [
      for (final n in state.diagram.nodeList)
        if (ids.contains(n.id)) n,
    ];
    if (nodes.isEmpty) return null;
    return BpmnClip(nodes, [
      for (final f in state.diagram.flowList)
        if (ids.contains(f.from) && ids.contains(f.to)) f,
    ]);
  }

  /// Adds the clip's nodes and internal flows under new ids and selects them. With [at] the clip's top-left corner lands there; without it
  /// the clip is nudged 40px down-right of where it came from until it does not sit exactly on an existing node. Each pasted node joins
  /// the lane it lands in. One undo step.
  void pasteClip(BpmnClip clip, {Offset? at}) {
    if (clip.isEmpty) return;
    final minX = clip.nodes.map((n) => n.x).reduce((a, b) => a < b ? a : b);
    final minY = clip.nodes.map((n) => n.y).reduce((a, b) => a < b ? a : b);
    var dx = at == null ? 0.0 : at.dx - minX,
        dy = at == null ? 0.0 : at.dy - minY;
    if (at == null) {
      bool clash() => clip.nodes.any(
        (c) => state.diagram.nodeList.any(
          (n) => (n.x - (c.x + dx)).abs() < 1 && (n.y - (c.y + dy)).abs() < 1,
        ),
      );
      for (var i = 0; i < 50 && (i == 0 || clash()); i++) {
        dx += 40;
        dy += 40;
      }
    }
    _checkpoint();
    var d = state.diagram;
    final map = <String, String>{};
    for (final n in clip.nodes) {
      final id = IdGen.next('bn');
      map[n.id] = id;
      d = d.addNode(
        BpmnNode(
          id: id,
          type: n.type,
          x: n.x + dx,
          y: n.y + dy,
          label: n.label,
          properties: n.properties,
        ),
      );
    }
    for (final f in clip.flows) {
      final a = map[f.from], b = map[f.to];
      if (a != null && b != null) {
        d = d.connect(
          BpmnFlow(
            id: IdGen.next('bf'),
            from: a,
            to: b,
            label: f.label,
            condition: f.condition,
            isDefault: f.isDefault,
          ),
        );
      }
    }
    for (final e in lanesForNodes(d, map.values).entries) {
      final n = d.node(e.key);
      if (n != null)
        d = d.moveNode(
          e.key,
          n.x,
          n.y,
          laneId: e.value,
          clearLane: e.value == null,
        );
    }
    state = state.copyWith(diagram: d);
    selectNodes(map.values);
    unawaited(validate());
  }

  /// Moves every selected node by [dx],[dy]. One undo step per call. Does nothing with an empty selection.
  void nudgeSelected(double dx, double dy) {
    final ids = state.selectedNodeIds;
    if (ids.isEmpty || (dx == 0 && dy == 0)) return;
    _checkpoint();
    var d = state.diagram;
    for (final id in ids) {
      final n = d.node(id);
      if (n != null) d = d.moveNode(id, n.x + dx, n.y + dy);
    }
    state = state.copyWith(diagram: d);
  }

  /// Lines the selected nodes up on their leftmost x (or topmost y). Needs two or more. One undo step.
  void alignSelected({required bool horizontal}) {
    final nodes = [
      for (final id in state.selectedNodeIds)
        if (state.diagram.node(id) case final n?) n,
    ];
    if (nodes.length < 2) return;
    _checkpoint();
    var d = state.diagram;
    if (horizontal) {
      final x = nodes.map((n) => n.x).reduce((a, b) => a < b ? a : b);
      for (final n in nodes) {
        d = d.moveNode(n.id, x, n.y);
      }
    } else {
      final y = nodes.map((n) => n.y).reduce((a, b) => a < b ? a : b);
      for (final n in nodes) {
        d = d.moveNode(n.id, n.x, y);
      }
    }
    state = state.copyWith(diagram: d);
  }

  void dragNode(String id, double x, double y) {
    state = state.copyWith(diagram: state.diagram.moveNode(id, x, y));
  }

  /// Moves every node in [starts] (id -> position when the drag began) by [dx],[dy]. No undo step until [endDragGroup].
  void dragGroup(Map<String, Offset> starts, double dx, double dy) {
    var d = state.diagram;
    for (final e in starts.entries) {
      d = d.moveNode(e.key, e.value.dx + dx, e.value.dy + dy);
    }
    state = state.copyWith(diagram: d);
  }

  /// Ends a group drag with one undo step. [before] is the diagram as it was when the drag began. [lanes] (node id -> lane id, null for
  /// none) re-assigns lane membership as part of the same step.
  void endDragGroup(
    BpmnDiagram before, {
    Map<String, String?> lanes = const {},
  }) {
    var now = state.diagram;
    for (final e in lanes.entries) {
      final n = now.node(e.key);
      if (n != null)
        now = now.moveNode(
          e.key,
          n.x,
          n.y,
          laneId: e.value,
          clearLane: e.value == null,
        );
    }
    final changed = before.nodeList.any((node) {
      final after = now.node(node.id);
      return after == null ||
          node.x != after.x ||
          node.y != after.y ||
          node.laneId != after.laneId;
    });
    if (!changed) return;

    state = state.copyWith(diagram: before);
    _checkpoint();
    state = state.copyWith(diagram: now);
  }

  /// Captures the immutable pre-drag diagram. [dragNode] can then update the
  /// live canvas without creating an undo entry for every pointer movement.
  void beginNodeDrag() {
    _nodeDragBefore = state.diagram;
  }

  void endDragNode(String id, {String? laneId, bool clearLane = false}) {
    final node = state.diagram.node(id);
    final before = _nodeDragBefore ?? state.diagram;
    _nodeDragBefore = null;
    if (node == null) return;

    final next = state.diagram.moveNode(
      id,
      node.x,
      node.y,
      laneId: laneId,
      clearLane: clearLane,
    );
    final updated = next.node(id);
    if (updated == null ||
        (node.x == updated.x &&
            node.y == updated.y &&
            node.laneId == updated.laneId)) {
      return;
    }

    // Restore the drag-start snapshot only long enough for _checkpoint to
    // record it; then apply the final position and lane assignment.
    state = state.copyWith(diagram: before);
    _checkpoint();
    state = state.copyWith(diagram: next);
  }

  void updateNodeLabel(String id, String label) {
    final node = state.diagram.node(id);
    if (node == null || node.label == label) return;
    _checkpoint();
    state = state.copyWith(
      diagram: state.diagram.updateNode(node.copyWith(label: label)),
    );
  }

  void updateNodeProperties(String id, Map<String, dynamic> properties) {
    final node = state.diagram.node(id);
    if (node == null) return;
    _checkpoint();
    state = state.copyWith(
      diagram: state.diagram.updateNode(node.copyWith(properties: properties)),
    );
    unawaited(validate());
  }

  void startConnection(String fromNodeId, Offset cursor) => state = state
      .copyWith(connectingFromNodeId: fromNodeId, connectingCursor: cursor);

  void updateConnectionCursor(Offset cursor) {
    if (!state.isConnecting) return;
    state = state.copyWith(connectingCursor: cursor);
  }

  void cancelConnection() => state = state.copyWith(clearConnecting: true);

  void completeConnection(String toNodeId) {
    final fromId = state.connectingFromNodeId;
    state = state.copyWith(clearConnecting: true);
    if (fromId == null || fromId == toNodeId) return;
    _checkpoint();
    final id = IdGen.next('bf');
    state = state.copyWith(
      diagram: state.diagram.connect(
        BpmnFlow(id: id, from: fromId, to: toNodeId),
      ),
    );
    selectFlow(id);
    unawaited(validate());
  }

  void setFlowCondition(String flowId, String condition) {
    final flow = state.diagram.flows[flowId];
    if (flow == null) return;
    _checkpoint();
    state = state.copyWith(
      diagram: state.diagram.updateFlow(flow.copyWith(condition: condition)),
    );
  }

  String addNote(double x, double y) {
    _checkpoint();
    final id = IdGen.next('note');
    state = state.copyWith(
      diagram: state.diagram.putNote(BpmnNote(id: id, x: x, y: y)),
    );
    return id;
  }

  void updateNoteText(String id, String text) {
    final n = state.diagram.notes[id];
    final t = text.length > BpmnNote.maxText
        ? text.substring(0, BpmnNote.maxText)
        : text;
    if (n == null || n.text == t) return;
    _checkpoint();
    state = state.copyWith(diagram: state.diagram.putNote(n.copyWith(text: t)));
  }

  /// Captures the note's pre-drag snapshot without recording an undo step
  /// until the gesture actually changes its position.
  void beginNoteDrag() {
    _noteDragBefore = state.diagram;
  }

  void endNoteDrag(String id) {
    final before = _noteDragBefore;
    _noteDragBefore = null;
    if (before == null) return;

    final original = before.notes[id];
    final current = state.diagram.notes[id];
    if (original == null ||
        current == null ||
        (original.x == current.x && original.y == current.y)) {
      return;
    }

    final after = state.diagram;
    state = state.copyWith(diagram: before);
    _checkpoint();
    state = state.copyWith(diagram: after);
  }

  void dragNote(String id, double x, double y) {
    final n = state.diagram.notes[id];
    if (n != null)
      state = state.copyWith(
        diagram: state.diagram.putNote(n.copyWith(x: x, y: y)),
      );
  }

  void removeNote(String id) {
    if (!state.diagram.notes.containsKey(id)) return;
    _checkpoint();
    state = state.copyWith(diagram: state.diagram.removeNote(id));
  }

  /// Sets the text drawn on a flow. One undo step; an unchanged label records nothing.
  void setFlowLabel(String flowId, String label) {
    final flow = state.diagram.flows[flowId];
    if (flow == null || flow.label == label) return;
    _checkpoint();
    state = state.copyWith(
      diagram: state.diagram.updateFlow(flow.copyWith(label: label)),
    );
  }

  void setFlowDefault(String flowId, bool isDefault) {
    final flow = state.diagram.flows[flowId];
    if (flow == null) return;
    _checkpoint();
    state = state.copyWith(
      diagram: state.diagram.updateFlow(flow.copyWith(isDefault: isDefault)),
    );
  }

  void addLane() {
    _checkpoint();
    final order = state.diagram.lanes.length;
    state = state.copyWith(
      diagram: state.diagram.addLane(
        BpmnLane(
          id: IdGen.next('lane'),
          name: 'Lane ${order + 1}',
          order: order,
        ),
      ),
    );
  }

  /// Sets or clears (null) the process's MCP exposure settings.
  void setMcp(Map<String, dynamic>? mcp) {
    _checkpoint();
    state = state.copyWith(
      diagram: mcp == null
          ? state.diagram.copyWith(clearMcp: true)
          : state.diagram.copyWith(mcp: mcp),
    );
  }

  void renameLane(String laneId, String name) {
    _checkpoint();
    final lanes = state.diagram.lanes
        .map((l) => l.id == laneId ? l.copyWith(name: name) : l)
        .toList();
    state = state.copyWith(diagram: state.diagram.copyWith(lanes: lanes));
  }

  void removeLane(String laneId) {
    _checkpoint();
    state = state.copyWith(diagram: state.diagram.removeLane(laneId));
  }

  void undo() {
    if (_undoStack.isEmpty) return;
    _redoStack.add(state.diagram);
    final previous = _undoStack.removeLast();
    state = state.copyWith(
      diagram: previous,
      canUndo: _undoStack.isNotEmpty,
      canRedo: true,
      clearSelectedNode: true,
      clearSelectedFlow: true,
    );
    _syncPersistenceState(previous);
    unawaited(validate());
  }

  void redo() {
    if (_redoStack.isEmpty) return;
    _undoStack.add(state.diagram);
    final next = _redoStack.removeLast();
    state = state.copyWith(
      diagram: next,
      canUndo: true,
      canRedo: _redoStack.isNotEmpty,
      clearSelectedNode: true,
      clearSelectedFlow: true,
    );
    _syncPersistenceState(next);
    unawaited(validate());
  }

  /// Validates on the server (structure, flows, reference checks and each node's config schema).
  Future<void> validate() async {
    if (_disposed) return;
    final generation = ++_validationGeneration;
    final diagram = state.diagram;
    state = state.copyWith(validating: true);
    try {
      final report = await _repo.validateDiagram(diagram);
      if (_disposed || generation != _validationGeneration) return;
      // Validation belongs to the exact immutable snapshot sent to the
      // repository. Never attach an older report to a diagram edited in flight.
      if (!identical(state.diagram, diagram)) {
        state = state.copyWith(validating: false);
        return;
      }
      state = state.copyWith(diagnostics: [...report], validating: false);
    } catch (e) {
      if (_disposed || generation != _validationGeneration) return;
      state = state.copyWith(
        validating: false,
        errorMessage: 'Validation failed: ${_message(e)}',
      );
    }
  }

  /// Reserves the editor against saves/publishes while a host-owned
  /// lifecycle mutation (such as deleting this draft) is in flight.
  ///
  /// The host must pair a successful begin with [endLifecycleOperation] in a
  /// finally block. This prevents an editor write from recreating a resource
  /// after the host has deleted it.
  bool beginLifecycleOperation() {
    if (_disposed || state.saving) return false;
    state = state.copyWith(saving: true, clearError: true);
    return true;
  }

  /// Releases a reservation created by [beginLifecycleOperation].
  void endLifecycleOperation() {
    if (_disposed) return;
    state = state.copyWith(saving: false);
  }

  Future<bool> save() async {
    if (_disposed || state.saving) return false;
    final generation = ++_saveGeneration;
    final diagram = state.diagram;
    state = state.copyWith(saving: true, clearError: true);
    try {
      final saved = await _repo.saveDiagram(diagram);
      if (_disposed || generation != _saveGeneration) return false;

      final unchanged = identical(state.diagram, diagram);
      _savedContentKey = _contentKey(diagram);
      state = state.copyWith(
        saving: false,
        // A successful save of an older snapshot still advances the server
        // revision, but must not mark newer in-memory edits as clean.
        dirty: _contentKey(state.diagram) != _savedContentKey,
        diagram: unchanged
            ? saved
            : state.diagram.copyWith(revision: saved.revision),
      );
      return true;
    } catch (e) {
      if (_disposed || generation != _saveGeneration) return false;
      state = state.copyWith(
        saving: false,
        errorMessage: 'Save failed: ${_message(e)}',
      );
      return false;
    }
  }

  /// Saves the edit buffer, then freezes it as the next immutable version (only valid processes publish).
  Future<void> publish() async {
    if (_disposed || state.saving || !await save() || state.dirty)
      return; // a second click while a save/publish is running does nothing
    if (_disposed) return;
    state = state.copyWith(saving: true); // keeps Save and Publish disabled (and the spinner on) until the server answers
    try {
      final version = await _repo.publishDiagram(state.diagram.id);
      if (_disposed) return;
      _publishedContentKey = _contentKey(state.diagram);
      _publishedVersion = version;
      state = state.copyWith(
        saving: false,
        publishedVersion: version,
        clearError: true,
      );
    } catch (e) {
      if (_disposed) return;
      state = state.copyWith(
        saving: false,
        errorMessage: 'Publish failed: ${_message(e)}',
      );
    }
  }

  /// Marks nodes on the canvas (the path of a run); an empty set clears the marks.
  void setHighlight(Set<String> nodeIds) =>
      state = state.copyWith(highlight: nodeIds);

  /// Reconciles a lifecycle operation's persisted result with the open editor.
  ///
  /// Rename is the only in-place lifecycle operation: it preserves the current
  /// selection and undo history while marking the returned server revision clean.
  void acceptSavedDiagram(BpmnDiagram diagram) {
    // A lifecycle save (currently rename) replaces the editor snapshot. Any
    // validation/save completion started against the previous snapshot must
    // not update this editor state after the replacement.
    _validationGeneration++;
    _saveGeneration++;
    _savedContentKey = _contentKey(diagram);
    state = state.copyWith(
      diagram: diagram,
      dirty: false,
      saving: false,
      validating: false,
      clearError: true,
    );
    // Revalidate the accepted snapshot rather than leaving the previous
    // snapshot's in-flight validation to determine when the editor unblocks.
    unawaited(validate());
  }

  /// BPMN 2.0 XML of the *saved* process, produced by the server's exporter.
  Future<String> exportXml() => _repo.exportBpmn(state.diagram.id);
}
