import 'package:flutter_test/flutter_test.dart';
import 'package:wy_plugin_core/wy_plugin_core.dart';

void main() {
  test('public barrel exposes and validates capability contracts', () {
    const manifest = StudioCapabilityManifest(
      id: 'sample',
      version: '1.0.0',
      name: 'Sample capability',
      description: 'A test capability',
      contributions: [
        StudioCapabilityContribution(
          id: 'sample.editor',
          kind: StudioContributionKind.editor,
          version: '1.0.0',
        ),
      ],
      studioModes: {'agent'},
    );

    expect(validateStudioCapabilityManifests([manifest]), isEmpty);
    expect(
      validateStudioCapabilityManifests([manifest, manifest]),
      contains('Duplicate Studio capability ID "sample".'),
    );
  });
}
