import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_plugin_core/host/required_host_provider.dart';

void main() {
  test('required host provider fails with the capability name when uncomposed',
      () {
    final provider = requiredHostProvider<String>('ExampleHost');
    final container = ProviderContainer();
    addTearDown(container.dispose);

    expect(
      () => container.read(provider),
      throwsA(
        isA<StateError>().having(
          (error) => error.message,
          'message',
          contains('ExampleHost'),
        ),
      ),
    );
  });

  test('required host provider accepts an explicit application override', () {
    final provider = requiredHostProvider<String>('ExampleHost');
    final container = ProviderContainer(
      overrides: [provider.overrideWithValue('host-adapter')],
    );
    addTearDown(container.dispose);

    expect(container.read(provider), 'host-adapter');
  });

  test('required host provider rejects an empty contract name', () {
    expect(
      () => requiredHostProvider<String>('  '),
      throwsArgumentError,
    );
  });
}
