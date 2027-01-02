import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_studio_core/providers/run_provider.dart';

import 'app.dart';
import 'studio_bootstrap_overrides.dart';
import 'studio_error_reporting.dart';

/// Creates the root provider container and starts the Studio application.
///
/// Keep process startup here. Provider overrides and global error-handler
/// installation are delegated to focused bootstrap modules.
void bootstrapWayangStudio() {
  final container = createStudioBootstrapContainer();
  installStudioErrorReporting(container);

  runApp(
    UncontrolledProviderScope(
      container: container,
      child: WayangStudioApp(
        onCapturedErrorReported: () {
          container.read(lastErrorProvider.notifier).state = null;
        },
      ),
    ),
  );
}
