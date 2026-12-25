import 'package:flutter/foundation.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'app.dart';
import 'providers/run_provider.dart';

void main() {
  final container = ProviderContainer();
  final previous = FlutterError.onError;
  FlutterError.onError = (details) {
    container.read(lastErrorProvider.notifier).state =
        captureError(details.exception, details.stack);
    (previous ?? FlutterError.presentError)(details);
  };
  PlatformDispatcher.instance.onError = (error, stack) {
    container.read(lastErrorProvider.notifier).state = captureError(error, stack);
    return false;
  };
  runApp(UncontrolledProviderScope(
      container: container,
      child: WayangStudioApp(
        onCapturedErrorReported: () =>
            container.read(lastErrorProvider.notifier).state = null,
      )));
}
