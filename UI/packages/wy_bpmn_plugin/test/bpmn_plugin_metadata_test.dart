import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn_plugin.dart';
import 'package:wy_plugin_core/plugins/capability_manifest.dart';

void main() {
  const plugin = BpmnPlugin();

  test('declares a stable process-designer identity', () {
    expect(plugin.id, 'bpmn');
    expect(plugin.name, 'Process Designer');
    expect(plugin.description, contains('BPMN'));
  });

  test('publishes editor and document-schema capabilities', () {
    final manifest = plugin.capabilityManifest;
    expect(manifest.id, 'bpmn');
    expect(manifest.version, '1.0.0');
    expect(
      manifest.contributions.map((contribution) => contribution.kind),
      contains(StudioContributionKind.editor),
    );
    expect(
      manifest.contributions.map((contribution) => contribution.kind),
      contains(StudioContributionKind.documentSchema),
    );
    expect(manifest.engineIds, contains('wayang.bpmn'));
    expect(manifest.studioModes, contains('process'));
  });

  test('exposes a process-designer navigation entry', () {
    expect(plugin.navEntry.label, 'Process Designer');
    expect(plugin.navEntry.icon, isNotNull);
    expect(plugin.navEntry.builder, isNotNull);
  });
}
