import 'package:flutter/foundation.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_panels_host.dart' as bpmn_host;

import 'app.dart';
import 'registry.dart';
import 'package:wy_mapper/mapper/mapping_field.dart';
import 'package:wy_studio_core/studio/node_catalog_provider.dart' as studio_nodes;
import 'package:wy_studio_core/providers/component_provider.dart'
    as studio_components;
import 'package:wy_studio_core/providers/definition_provider.dart'
    as studio_defs;
import 'package:wy_studio_core/providers/repository_provider.dart';
import 'package:wy_studio_core/providers/run_provider.dart';
import 'package:wy_schema/wy_schema.dart' show DefinitionKind;

void main() {
  final container = ProviderContainer(
    overrides: [
      studioCapabilityManifestsProvider.overrideWith(
        (ref) => ref.watch(studioPluginCatalogProvider).capabilityManifests,
      ),
      bpmn_host.nodeCatalogProvider.overrideWith(
        (ref) => ref.watch(studio_nodes.nodeCatalogProvider.future),
      ),
      bpmn_host.componentCatalogProvider.overrideWith(
        (ref) async {
          final entries = await ref
              .watch(studio_components.componentCatalogProvider.future);
          return [
            for (final e in entries)
              bpmn_host.BpmnComponentCatalogEntry(
                id: e.id,
                version: e.version,
                kind: e.kind,
                displayName: e.displayName,
                uiHints: e.uiHints,
              ),
          ];
        },
      ),
      bpmn_host.agentChoicesProvider.overrideWith(
        (ref) async {
          final defs = await ref
              .watch(repositoryProvider)
              .listDefinitions(DefinitionKind.agent);
          return [
            for (final d in defs)
              bpmn_host.BpmnAgentChoice(id: d.id, label: d.name),
          ];
        },
      ),
      bpmn_host.definitionsProvider.overrideWith(
        (ref, kind) => ref.watch(studio_defs.definitionsProvider(kind).future),
      ),
      bpmn_host.mappingFieldBuilderProvider.overrideWithValue(
        ({
          required bool output,
          required String nodeId,
          required Map<String, dynamic> props,
          bool decisionInputs = false,
        }) =>
            mappingFieldBuilder(
          output: output,
          nodeId: nodeId,
          props: props,
          decisionInputs: decisionInputs,
        ),
      ),
    ],
  );
  final previous = FlutterError.onError;
  FlutterError.onError = (details) {
    container.read(lastErrorProvider.notifier).state =
        captureError(details.exception, details.stack);
    (previous ?? FlutterError.presentError)(details);
  };
  PlatformDispatcher.instance.onError = (error, stack) {
    container.read(lastErrorProvider.notifier).state =
        captureError(error, stack);
    return false;
  };
  runApp(UncontrolledProviderScope(
      container: container,
      child: WayangStudioApp(
        onCapturedErrorReported: () =>
            container.read(lastErrorProvider.notifier).state = null,
      )));
}
