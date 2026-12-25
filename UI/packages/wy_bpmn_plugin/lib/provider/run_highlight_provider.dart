import 'package:flutter_riverpod/legacy.dart';

/// Node ids to highlight for the run currently selected in Studio's execution
/// inspector. The target process is tracked separately so another open process
/// never inherits this run's node ids.
final runHighlightProvider = StateProvider<Set<String>>((ref) => const {});

/// Process that owns [runHighlightProvider]. Null means no external run path
/// is currently targeted at the BPMN editor.
final runHighlightProcessIdProvider = StateProvider<String?>((ref) => null);

/// The BPMN process currently open in the Studio editor.
final activeBpmnDiagramIdProvider = StateProvider<String?>((ref) => null);
