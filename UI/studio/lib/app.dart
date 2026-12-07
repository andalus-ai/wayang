import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'package:wy_core/wy_core.dart';
import 'package:wy_feedback_plugin/feedback/feedback_host.dart';
import 'package:wy_internal_plugin/channels/channels_host.dart';
import 'package:wy_agent_plugin/mcp/mcp_host.dart';
import 'features/channels/studio_channels_host.dart';
import 'features/mcp/studio_mcp_host.dart';
import 'features/shell/app_shell.dart';
import 'providers/settings_provider.dart';
import 'features/feedback/studio_feedback_host.dart';

class WayangStudioApp extends ConsumerWidget {
  const WayangStudioApp({super.key, this.onCapturedErrorReported});

  final VoidCallback? onCapturedErrorReported;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final themeMode = ref.watch(themeModeProvider);

    return ProviderScope(
      overrides: [
        feedbackHostProvider.overrideWith(
          (providerRef) => StudioFeedbackHost(
            providerRef,
            onCapturedErrorReported: onCapturedErrorReported,
          ),
        ),
        channelsHostProvider.overrideWith(
          (providerRef) => StudioChannelsHost(providerRef),
        ),
        mcpHostProvider.overrideWith(
          (providerRef) => StudioMcpHost(providerRef),
        ),
      ],
      child: MaterialApp(
        title: 'Wayang Studio',
        debugShowCheckedModeBanner: false,
        themeMode: themeMode,
        theme: AppTheme.light(),
        darkTheme: AppTheme.dark(),
        home: const AppShell(),
      ),
    );
  }
}
