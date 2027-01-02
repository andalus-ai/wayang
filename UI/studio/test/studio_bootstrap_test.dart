import 'package:flutter_test/flutter_test.dart';

import 'package:wayang_studio/registry.dart';
import 'package:wayang_studio/studio_bootstrap_overrides.dart';

void main() {
  group('Studio bootstrap composition', () {
    test('creates the root container with the validated plugin catalog', () {
      final container = createStudioBootstrapContainer();
      addTearDown(container.dispose);

      final catalog = container.read(studioPluginCatalogProvider);
      expect(catalog.plugins, isNotEmpty);
      expect(catalog.capabilityManifests, isNotEmpty);
    });
  });
}
