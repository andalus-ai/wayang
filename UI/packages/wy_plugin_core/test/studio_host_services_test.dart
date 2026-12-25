import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_plugin_core/wy_plugin_core.dart';

class _FakeHostServices implements StudioHostServices {
  @override
  String? activeSection = 'dashboard';

  String? navigatedTo;
  String? message;
  StudioHostMessageTone? messageTone;
  String? copiedText;
  bool confirmation = true;

  @override
  void navigateTo(String destinationKey) => navigatedTo = destinationKey;

  @override
  void showMessage(
    String value, {
    StudioHostMessageTone tone = StudioHostMessageTone.info,
  }) {
    message = value;
    messageTone = tone;
  }

  @override
  Future<bool> confirm({
    required String title,
    required String message,
    String confirmLabel = 'Continue',
    bool destructive = false,
  }) async => confirmation;

  @override
  Future<void> copyText(String text) async => copiedText = text;
}

void main() {
  test('host services must be explicitly supplied by the application', () {
    final container = ProviderContainer();
    addTearDown(container.dispose);

    expect(
      () => container.read(studioHostServicesProvider),
      throwsStateError,
    );
  });

  test('plugins can use the host's navigation, message, confirm and copy APIs',
      () async {
    final host = _FakeHostServices();
    final container = ProviderContainer(
      overrides: [studioHostServicesProvider.overrideWithValue(host)],
    );
    addTearDown(container.dispose);

    final services = container.read(studioHostServicesProvider);
    expect(services.activeSection, 'dashboard');

    services.navigateTo('runs');
    services.showMessage('Saved', tone: StudioHostMessageTone.success);
    final confirmed = await services.confirm(
      title: 'Delete item?',
      message: 'This cannot be undone.',
      confirmLabel: 'Delete',
      destructive: true,
    );
    await services.copyText('run-123');

    expect(host.navigatedTo, 'runs');
    expect(host.message, 'Saved');
    expect(host.messageTone, StudioHostMessageTone.success);
    expect(confirmed, isTrue);
    expect(host.copiedText, 'run-123');
  });
}
