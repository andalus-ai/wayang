import 'package:flutter_riverpod/flutter_riverpod.dart';

/// The tone a Studio host should use when presenting a plugin-originated
/// message. The host decides the visual treatment.
enum StudioHostMessageTone { info, success, warning, error }

/// Cross-cutting capabilities a plugin may request from its containing
/// Studio application.
///
/// This deliberately excludes feature repositories, API clients, tenant
/// configuration, authorization decisions and persistence. Those are
/// feature-specific contracts owned by the plugin that needs them, with
/// implementations supplied by the host.
abstract interface class StudioHostServices {
  /// Stable key of the currently selected host section, if one is selected.
  String? get activeSection;

  /// Ask the host to navigate to one of its registered destinations.
  ///
  /// Unknown destinations should be ignored or reported by the host rather
  /// than creating an implicit route.
  void navigateTo(String destinationKey);

  /// Present a short, non-sensitive status message using host UI conventions.
  void showMessage(
    String message, {
    StudioHostMessageTone tone = StudioHostMessageTone.info,
  });

  /// Ask for confirmation using host-owned dialog/accessibility conventions.
  Future<bool> confirm({
    required String title,
    required String message,
    String confirmLabel = 'Continue',
    bool destructive = false,
  });

  /// Copy text using the host's platform integration.
  Future<void> copyText(String text);
}

/// The host must override this provider at its application composition root
/// before rendering a plugin that consumes host services.
final studioHostServicesProvider = Provider<StudioHostServices>((ref) {
  throw StateError(
    'StudioHostServices has not been provided by the containing application.',
  );
});
