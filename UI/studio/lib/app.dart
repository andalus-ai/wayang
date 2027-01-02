import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'package:wy_core/wy_core.dart';

import 'features/shell/app_shell.dart';
import 'package:wy_studio_core/providers/settings_provider.dart';
import 'studio_host_composition.dart';

class WayangStudioApp extends ConsumerWidget {
  const WayangStudioApp({super.key, this.onCapturedErrorReported});

  final VoidCallback? onCapturedErrorReported;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final themeMode = ref.watch(themeModeProvider);

    return ProviderScope(
      overrides: studioHostOverrides(
        onCapturedErrorReported: onCapturedErrorReported,
      ),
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
