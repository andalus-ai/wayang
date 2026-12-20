import 'package:flutter/widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_provider.dart';
import 'package:wy_core/wy_core.dart';

import 'provider/project_provider.dart';

/// Confirms that the active BPMN editor can leave its current project scope.
Future<bool> confirmWorkspaceProjectScopeChange(
  BuildContext context,
  WidgetRef ref,
) async {
  if (!ref.read(unsavedEditorsProvider).contains('bpmn')) return true;

  final editor = ref.read(bpmnControllerProvider);
  if (!editor.dirty) return true;

  final canLeave = await confirmBpmnDiscardEdits(
    context,
    what: 'process "${editor.diagram.name}"',
    save: () => ref.read(bpmnControllerProvider.notifier).save(),
  );
  return canLeave && context.mounted;
}

/// Applies a project scope and clears the process selected in the old scope.
void applyWorkspaceProjectScope(WidgetRef ref, String? projectId) {
  ref.read(activeProjectIdProvider.notifier).state = projectId;
  ref.read(activeBpmnDiagramIdProvider.notifier).state = null;
}

/// Changes the Studio project scope without abandoning an unsaved BPMN draft.
///
/// The active process is cleared only after the existing save/discard guard
/// accepts the transition. The project-scoped catalog can then select a
/// process from the new scope.
Future<bool> changeWorkspaceProjectScope(
  BuildContext context,
  WidgetRef ref,
  String? projectId,
) async {
  if (ref.read(activeProjectIdProvider) == projectId) return true;
  if (!await confirmWorkspaceProjectScopeChange(context, ref)) return false;
  applyWorkspaceProjectScope(ref, projectId);
  return true;
}


/// Prompts before abandoning unsaved BPMN changes in a project-scoped editor.
///
/// Saving only allows the transition when the controller confirms persistence;
/// a failed save leaves the current project scope active. Discarding explicitly
/// accepts the transition without attempting to persist the draft.
Future<bool> confirmBpmnDiscardEdits(
  BuildContext context, {
  required String what,
  required Future<bool> Function() save,
}) async {
  final confirmed = await showDialog<bool>(
    context: context,
    barrierDismissible: false,
    builder: (dialogContext) => AlertDialog(
      title: const Text('Unsaved changes'),
      content: Text('Save your changes to $what before leaving?'),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(dialogContext).pop(false),
          child: const Text('Stay here'),
        ),
        TextButton(
          onPressed: () => Navigator.of(dialogContext).pop(true),
          child: const Text('Discard'),
        ),
        FilledButton(
          onPressed: () async {
            final saved = await save();
            if (dialogContext.mounted) {
              Navigator.of(dialogContext).pop(saved);
            }
          },
          child: const Text('Save changes'),
        ),
      ],
    ),
  );
  return confirmed ?? false;
}
