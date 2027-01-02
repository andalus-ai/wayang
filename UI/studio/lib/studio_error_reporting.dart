import 'dart:ui';

import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_studio_core/providers/run_provider.dart';

/// Installs Flutter and platform error reporting against the application
/// provider container while preserving Flutter's previous error handler.
void installStudioErrorReporting(ProviderContainer container) {
  final previousFlutterErrorHandler = FlutterError.onError;

  FlutterError.onError = (details) {
    container.read(lastErrorProvider.notifier).state =
        captureError(details.exception, details.stack);
    (previousFlutterErrorHandler ?? FlutterError.presentError)(details);
  };

  PlatformDispatcher.instance.onError = (error, stack) {
    container.read(lastErrorProvider.notifier).state =
        captureError(error, stack);
    return false;
  };
}
