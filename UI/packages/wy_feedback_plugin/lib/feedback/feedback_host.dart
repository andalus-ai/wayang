import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'feedback_model.dart';

/// Host capabilities required by the feedback feature.
///
/// The plugin owns its feedback DTOs and UI. The containing application
/// adapts its repository, API configuration, navigation and error lifecycle
/// to this narrow port. No Studio implementation types cross this boundary.
abstract interface class FeedbackHost {
  String? get activeSection;

  /// Base URL only; credentials and tenant context are never exposed.
  String get apiBaseUrl;

  Future<Map<String, dynamic>> sendFeedback(
    Map<String, dynamic> request,
  );

  Future<List<FeedbackItem>> listFeedback({
    String? kind,
    int limit = 100,
    String? before,
  });

  Future<String> exportFeedbackCsv({String? kind});

  Future<FeedbackSummary> feedbackSummary();

  Future<void> setFeedbackStatus(String id, {required bool done});

  /// Clear the host's captured error after its report was successfully sent.
  void clearCapturedError();
}

/// The host application must override this provider at its composition root.
final feedbackHostProvider = Provider<FeedbackHost>((ref) {
  throw StateError(
    'FeedbackHost has not been provided by the containing application.',
  );
});

/// Error information captured by the host and explicitly offered to the user
/// for inclusion in a feedback report.
class FeedbackCapturedError {
  const FeedbackCapturedError({required this.message, this.stack = ''});

  final String message;
  final String stack;
}
