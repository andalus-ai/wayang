import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/theme.dart';

import 'panel_section.dart';

/// Compatibility facade for the compact WDS panel section label.
/// New code should depend on [WdsPanelSectionLabel] directly.
class PanelSectionLabel extends StatelessWidget {
  const PanelSectionLabel(this.text, {super.key, this.trailing});
  final String text;
  final Widget? trailing;

  @override
  Widget build(BuildContext context) =>
      WdsPanelSectionLabel(text, trailing: trailing);
}

Future<bool> showConfirmDialog(
  BuildContext context, {
  required String title,
  required String message,
  String confirmLabel = 'Confirm',
  bool destructive = false,
}) async {
  final result = await showDialog<bool>(
    context: context,
    builder: (ctx) => AlertDialog(
      backgroundColor: AppColors.darkSurfaceRaised,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(AppRadius.lg),
      ),
      title: Text(title),
      content: Text(
        message,
        style: const TextStyle(color: AppColors.textSecondaryDark),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(ctx, false),
          child: const Text('Cancel'),
        ),
        ElevatedButton(
          style: ElevatedButton.styleFrom(
            backgroundColor: destructive
                ? AppColors.danger
                : AppColors.primaryBright,
          ),
          onPressed: () => Navigator.pop(ctx, true),
          child: Text(confirmLabel),
        ),
      ],
    ),
  );
  return result ?? false;
}
