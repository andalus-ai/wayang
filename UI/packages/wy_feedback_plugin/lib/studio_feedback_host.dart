import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_feedback_plugin/feedback/feedback_host.dart';
import 'package:wy_feedback_plugin/feedback/feedback_model.dart';

import 'package:wy_studio_core/providers/api_config_provider.dart';
import 'package:wy_studio_core/providers/navigation_provider.dart';
import 'package:wy_studio_core/providers/repository_provider.dart';

/// Studio's adapter from its application-owned API/repository state to the
/// feedback plugin's feature-owned contract.
class StudioFeedbackHost implements FeedbackHost {
  StudioFeedbackHost(this._ref, {this.onCapturedErrorReported});

  final void Function()? onCapturedErrorReported;

  final Ref _ref;

  @override
  String? get activeSection => _ref.read(selectedNavKeyProvider);

  @override
  String get apiBaseUrl => _ref.read(apiConfigProvider).baseUrl;

  @override
  Future<Map<String, dynamic>> sendFeedback(
    Map<String, dynamic> request,
  ) =>
      _ref.read(repositoryProvider).sendFeedback(request);

  @override
  Future<List<FeedbackItem>> listFeedback({
    String? kind,
    int limit = 100,
    String? before,
  }) =>
      _ref.read(repositoryProvider).listFeedback(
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
  void clearCapturedError() => onCapturedErrorReported?.call();
}
