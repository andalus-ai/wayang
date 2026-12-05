import 'package:flutter/material.dart';
import '../features/bpmn/bpmn_screen.dart';
import 'capability_manifest.dart';
import 'plugin.dart';

class BpmnPlugin extends StudioPlugin {
  const BpmnPlugin();
  @override String get id => 'bpmn';
  @override String get name => 'Process Designer';
  @override String get description => 'BPMN processes: design, validate, publish, import and export.';
  @override IconData get icon => Icons.account_tree_rounded;
  @override
  StudioCapabilityManifest get capabilityManifest => const StudioCapabilityManifest(
    id: 'bpmn', version: '1.0.0', name: 'Process Designer',
    description: 'BPMN process authoring and validation.',
    contributions: [
      StudioCapabilityContribution(id: 'bpmn.process-editor', kind: StudioContributionKind.editor, version: '1.0.0', documentKind: 'wayang.process/v1'),
      StudioCapabilityContribution(id: 'bpmn.process-document', kind: StudioContributionKind.documentSchema, version: '1.0.0', documentKind: 'wayang.process/v1'),
    ],
    engineIds: ['wayang.bpmn'],
    studioModes: {'process'},
  );
  @override PluginNavEntry get navEntry => PluginNavEntry(label: 'Process Designer', icon: Icons.account_tree_rounded, builder: (context) => const BpmnScreen());
}
