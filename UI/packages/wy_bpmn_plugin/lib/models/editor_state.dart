import 'package:material_ui/material_ui.dart' hide DiagnosticLevel;

import '../bpmn.dart';

@immutable
class BpmnEditorState {
  const BpmnEditorState({
    this.loading = true,
    this.diagram = BpmnDiagram.empty,
    this.selectedNodeId,
    this.selectedNodeIds = const {},
    this.selectedFlowId,
    this.canUndo = false,
    this.canRedo = false,
    this.dirty = false,
    this.saving = false,
    this.diagnostics = const [],
    this.validating = false,
    this.connectingFromNodeId,
    this.connectingCursor,
    this.errorMessage,
    this.publishedVersion,
    this.highlight = const {},
  });

  final bool loading;
  final BpmnDiagram diagram;

  /// The one selected node, or null when none or several are selected (the inspector shows a node only when exactly one is).
  final String? selectedNodeId;

  /// Every selected node, including the single one above.
  final Set<String> selectedNodeIds;
  final String? selectedFlowId;
  final bool canUndo;
  final bool canRedo;
  final bool dirty;
  final bool saving;
  final List<BpmnDiagnostic> diagnostics;
  final bool validating;
  final String? connectingFromNodeId;
  final Offset? connectingCursor;
  final String? errorMessage;

  /// Set after a successful publish, until the next edit.
  final int? publishedVersion;

  /// Node ids to mark on the canvas (e.g. the path a run took); empty = none.
  final Set<String> highlight;

  bool get isConnecting => connectingFromNodeId != null;
  BpmnNode? get selectedNode =>
      selectedNodeId == null ? null : diagram.node(selectedNodeId!);
  BpmnFlow? get selectedFlow =>
      selectedFlowId == null ? null : diagram.flows[selectedFlowId];
  int get errorCount =>
      diagnostics.where((d) => d.severity == DiagnosticLevel.error).length;
  int get warningCount =>
      diagnostics.where((d) => d.severity == DiagnosticLevel.warning).length;

  BpmnEditorState copyWith({
    bool? loading,
    BpmnDiagram? diagram,
    String? selectedNodeId,
    Set<String>? selectedNodeIds,
    bool clearSelectedNode = false,
    bool clearPrimary = false,
    String? selectedFlowId,
    bool clearSelectedFlow = false,
    bool? canUndo,
    bool? canRedo,
    bool? dirty,
    bool? saving,
    List<BpmnDiagnostic>? diagnostics,
    bool? validating,
    String? connectingFromNodeId,
    bool clearConnecting = false,
    Offset? connectingCursor,
    String? errorMessage,
    bool clearError = false,
    int? publishedVersion,
    bool clearPublished = false,
    Set<String>? highlight,
  }) {
    return BpmnEditorState(
      loading: loading ?? this.loading,
      diagram: diagram ?? this.diagram,
      selectedNodeId: (clearSelectedNode || clearPrimary)
          ? null
          : (selectedNodeId ?? this.selectedNodeId),
      selectedNodeIds: clearSelectedNode
          ? const {}
          : (selectedNodeIds ?? this.selectedNodeIds),
      selectedFlowId: clearSelectedFlow
          ? null
          : (selectedFlowId ?? this.selectedFlowId),
      canUndo: canUndo ?? this.canUndo,
      canRedo: canRedo ?? this.canRedo,
      dirty: dirty ?? this.dirty,
      saving: saving ?? this.saving,
      diagnostics: diagnostics ?? this.diagnostics,
      validating: validating ?? this.validating,
      connectingFromNodeId: clearConnecting
          ? null
          : (connectingFromNodeId ?? this.connectingFromNodeId),
      connectingCursor: clearConnecting
          ? null
          : (connectingCursor ?? this.connectingCursor),
      errorMessage: clearError ? null : (errorMessage ?? this.errorMessage),
      publishedVersion: clearPublished
          ? null
          : (publishedVersion ?? this.publishedVersion),
      highlight: highlight ?? this.highlight,
    );
  }
}
