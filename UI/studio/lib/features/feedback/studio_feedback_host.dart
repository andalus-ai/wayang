import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_feedback_plugin/feedback/feedback_host.dart';

import '../../providers/api_config_provider.dart';
import '../../providers/navigation_provider.dart';
import '../../providers/repository_provider.dart';

/// Studio's adapter from its application-owned API/repository state to the
/// feedback plugin's feature-owned contract.
class StudioFeedbackHost implements FeedbackHost {
  StudioFeedbackHost(this._ref);

  final Ref _ref;

  @override
  String? get activeSection => _ref.read(selectedNavKeyProvider);

  @override
  String get apiBaseUrl => _ref.read(apiConfigProvider).baseUrl;

  @override
  Future<Map<String, dynamic>> sendFeedback(
    Map<String, dynamic> request,
  ) => _ref.read(repositoryProvider).sendFeedback(request);

  @override
  Future<List<FeedbackItem>> listFeedback({
    String? kind,
    int limit = 100,
    String? before,
  }) => _ref.read(repositoryProvider).listFeedback(
        kind: kind,
        limit: limit,
        before: before,
      );

  @override
  Future<String> exportFeedbackCsv({String? kind}) =>
      _ref.read(repositoryProvider).exportFeedbackCsv(kind: kind);

  @override
  Future<FeedbackSummary> feedbackSummary() =>
      _ref.read(repositoryProvider).feedbackSummary();

  @override
  Future<void> setFeedbackStatus(String id, {required bool done}) =>
      _ref.read(repositoryProvider).setFeedbackStatus(id, done: done);

  @override
  void clearCapturedError() {
    // Wired to Studio's captured-error lifecycle when the host error provider
    // is reintroduced in the reorganized app composition root.
  }
}
