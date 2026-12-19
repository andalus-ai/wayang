import 'package:flutter/widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_provider.dart';
import 'package:wy_core/wy_core.dart';

import 'provider/project_provider.dart';

/// Changes the Studio project scope without abandoning an unsaved BPMN draft.
///
/// The BPMN editor reports its dirty state through [unsavedEditorsProvider].
/// When it is dirty, reuse the editor's existing save/discard confirmation
/// before switching scope. Clearing the active process then lets the
/// project-scoped catalog select a process from the new scope.
Future<bool> changeWorkspaceProjectScope(
  BuildContext context,
  WidgetRef ref,
  String? projectId,
) async {
  if (ref.read(activeProjectIdProvider) == projectId) return true;

  if (ref.read(unsavedEditorsProvider).contains('bpmn')) {
    final editor = ref.read(bpmnControllerProvider);
    if (editor.dirty) {
      final canLeave = await confirmDiscardEdits(
        context,
        what: 'process "${editor.diagram.name}"',
        save: () => ref.read(bpmnControllerProvider.notifier).save(),
      );
      if (!canLeave || !context.mounted) return false;
    }
  }

  ref.read(activeProjectIdProvider.notifier).state = projectId;
  ref.read(activeBpmnDiagramIdProvider.notifier).state = null;
  return true;
}
