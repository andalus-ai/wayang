import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/api/api_client.dart';
import 'package:wayang_studio/providers/api_config_provider.dart';
import 'package:wayang_studio/providers/repository_provider.dart';

void main() {
  group('Studio application providers', () {
    test('API configuration defaults to the configured Wayang endpoint', () {
      final container = ProviderContainer();
      addTearDown(container.dispose);

      expect(
        container.read(apiConfigProvider).baseUrl,
        'http://localhost:8080',
      );
    });

    test('repository composition follows API configuration changes', () {
      final container = ProviderContainer();
      addTearDown(container.dispose);

      final initialRepository = container.read(repositoryProvider);
      container.read(apiConfigProvider.notifier).state = const ApiConfig(
        baseUrl: 'https://wayang.example.test',
        token: 'test-token',
        tenant: 'test-tenant',
      );

      final updatedRepository = container.read(repositoryProvider);
      expect(identical(initialRepository, updatedRepository), isFalse);
    });
  });
}
