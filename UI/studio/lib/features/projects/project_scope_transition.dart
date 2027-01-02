import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_provider.dart';
import 'package:wy_core/core/unsaved_edits.dart';
import 'package:wy_dmn_plugin/provider/dmn_provider.dart';

import 'provider/project_provider.dart';

/// Confirms that active BPMN and DMN editors can leave their current project scope.
Future<bool> confirmWorkspaceProjectScopeChange(
  BuildContext context,
  WidgetRef ref,
) async {
  final unsaved = ref.read(unsavedEditorsProvider);

  if (unsaved.contains('bpmn')) {
    final editor = ref.read(bpmnControllerProvider);
    if (editor.dirty) {
      final canLeave = await confirmBpmnDiscardEdits(
        context,
        what: 'process "${editor.diagram.name}"',
        save: () => ref.read(bpmnControllerProvider.notifier).save(),
      );
      if (!canLeave || !context.mounted) return false;
    }
  }

  // DMN dirty registrations are keyed by table id because the plugin can keep
  // multiple table controllers alive. Only the currently selected table owns
  // the visible editor and therefore participates in this project transition.
  final decisionTableId = ref.read(activeDecisionTableIdProvider);
  if (decisionTableId != null && unsaved.contains('dmn:$decisionTableId')) {
    final provider = dmnControllerProvider(decisionTableId);
    final subscription = ref.listenManual(provider, (_, __) {});
    try {
      final editor = subscription.read();
      if (editor.dirty) {
        final canLeave = await confirmBpmnDiscardEdits(
          context,
          what: 'decision table "${editor.table?.name ?? decisionTableId}"',
          save: () => ref.read(provider.notifier).save(),
        );
        if (!canLeave || !context.mounted) return false;
      }
    } finally {
      subscription.close();
    }
  }

  return true;
}

/// Applies a project scope and clears selections from the previous scope.
void applyWorkspaceProjectScope(WidgetRef ref, String? projectId) {
  ref.read(activeProjectIdProvider.notifier).state = projectId;
  ref.read(activeBpmnDiagramIdProvider.notifier).state = null;
  ref.read(activeDecisionTableIdProvider.notifier).state = null;
}

/// Changes the Studio project scope without abandoning unsaved BPMN or DMN drafts.
///
/// Active selections are cleared only after all dirty-editor confirmations
/// accept the transition. A failed save or a user cancellation leaves the
/// current project scope and selections unchanged.
Future<bool> changeWorkspaceProjectScope(
  BuildContext context,
  WidgetRef ref,
  String? projectId,
) async {
  if (ref.read(activeProjectIdProvider) == projectId) return true;
  if (!await confirmWorkspaceProjectScopeChange(context, ref)) return false;
  if (!context.mounted) return false;
  applyWorkspaceProjectScope(ref, projectId);
  return true;
}

/// Prompts before abandoning unsaved editor changes in a project-scoped editor.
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
