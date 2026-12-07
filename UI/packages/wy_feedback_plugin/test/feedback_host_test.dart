import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_feedback_plugin/feedback/feedback_host.dart';
import 'package:wy_feedback_plugin/feedback/feedback_model.dart';

class _FakeFeedbackHost implements FeedbackHost {
  @override
  String? activeSection = 'feedback';

  @override
  String apiBaseUrl = 'https://wayang.example';

  Map<String, dynamic>? sent;
  bool cleared = false;

  @override
  Future<Map<String, dynamic>> sendFeedback(Map<String, dynamic> request) async {
    sent = request;
    return {'id': 'feedback-1'};
  }

  @override
  Future<List<FeedbackItem>> listFeedback({
    String? kind,
    int limit = 100,
    String? before,
  }) async => [];

  @override
  Future<String> exportFeedbackCsv({String? kind}) async => 'id,kind';

  @override
  Future<FeedbackSummary> feedbackSummary() async => const FeedbackSummary(
        open: 0,
        openByKind: {},
        up: 0,
        down: 0,
        sampled: false,
      );

  @override
  Future<void> setFeedbackStatus(String id, {required bool done}) async {}

  @override
  void clearCapturedError() => cleared = true;
}

void main() {
  test('feedback host must be explicitly provided by the application', () {
    final container = ProviderContainer();
    addTearDown(container.dispose);

    expect(() => container.read(feedbackHostProvider), throwsStateError);
  });

  test('feedback plugin calls only the host-owned feature contract', () async {
    final host = _FakeFeedbackHost();
    final container = ProviderContainer(
      overrides: [feedbackHostProvider.overrideWithValue(host)],
    );
    addTearDown(container.dispose);

    final service = container.read(feedbackHostProvider);
    expect(service.activeSection, 'feedback');
    expect(service.apiBaseUrl, 'https://wayang.example');

    final request = feedbackRequest(
      kind: FeedbackKind.comment,
      message: 'A useful improvement',
    );
    await service.sendFeedback(request);
    service.clearCapturedError();

    expect(host.sent, request);
    expect(host.cleared, isTrue);
  });
}
