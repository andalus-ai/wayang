import 'package:material_ui/material_ui.dart';

import 'empty_state.dart';

/// Error placeholder with retry; with [needsSettings] it also offers to open Settings (connection and sign-in problems).
class ErrorView extends StatelessWidget {
  const ErrorView({
    super.key,
    required this.message,
    this.onRetry,
    this.needsSettings = false,
    this.onPressed,
  });
  final String message;
  final VoidCallback? onRetry;
  final bool needsSettings;
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) {
    final actions = <Widget>[
      if (onRetry != null)
        OutlinedButton.icon(
          onPressed: onRetry,
          icon: const Icon(Icons.refresh_rounded, size: 16),
          label: const Text('Retry'),
        ),
      if (needsSettings && onPressed != null)
        FilledButton.tonalIcon(
          onPressed: onPressed,
          icon: const Icon(Icons.settings_rounded, size: 16),
          label: const Text('Open Settings'),
        ),
    ];
    return WdsEmptyState(
      icon: needsSettings
          ? Icons.cloud_off_rounded
          : Icons.error_outline_rounded,
      title: needsSettings ? 'Cannot connect' : 'Something went wrong',
      description: message,
      action: actions.isEmpty
          ? null
          : Wrap(
              spacing: 8,
              runSpacing: 8,
              alignment: WrapAlignment.center,
              children: actions,
            ),
    );
  }
}
