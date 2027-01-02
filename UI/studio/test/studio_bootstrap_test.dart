import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import 'package:wayang_studio/registry.dart';
import 'package:wayang_studio/studio_bootstrap_overrides.dart';

void main() {
  group('Studio bootstrap composition', () {
    test('exposes capability manifests from the validated plugin catalog', () {
      final container = createStudioBootstrapContainer();
      addTearDown(container.dispose);

      expect(
        container.read(studioCapabilityManifestsProvider),
        container.read(studioPluginCatalogProvider).capabilityManifests,
      );
    });
  });
}
