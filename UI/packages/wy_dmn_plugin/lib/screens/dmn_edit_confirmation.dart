import 'package:material_ui/material_ui.dart';

/// Confirms leaving a dirty DMN editor and only permits a save transition
/// when persistence reports success.
Future<bool> confirmDmnEditorDiscardEdits(
  BuildContext context, {
  required String what,
  required Future<bool> Function() save,
}) async {
  final choice = await showDialog<String>(
    context: context,
    barrierDismissible: false,
    builder: (dialogContext) => AlertDialog(
      title: const Text('Unsaved changes'),
      content: Text('Save changes to $what before switching?'),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(dialogContext, 'cancel'),
          child: const Text('Cancel'),
        ),
        TextButton(
          onPressed: () => Navigator.pop(dialogContext, 'discard'),
          child: const Text('Discard'),
        ),
        FilledButton(
          onPressed: () => Navigator.pop(dialogContext, 'save'),
          child: const Text('Save'),
        ),
      ],
    ),
  );

  if (choice == 'discard') return true;
  if (choice != 'save') return false;

  return save();
}
