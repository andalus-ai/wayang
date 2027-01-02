import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_panels_host.dart' as bpmn_host;
import 'package:wy_mapper/mapper/mapping_field.dart';
import 'package:wy_schema/wy_schema.dart' show DefinitionKind;
import 'package:wy_studio_core/providers/component_provider.dart'
    as studio_components;
import 'package:wy_studio_core/providers/definition_provider.dart'
    as studio_defs;
import 'package:wy_studio_core/providers/repository_provider.dart';
import 'package:wy_studio_core/studio/node_catalog_provider.dart'
    as studio_nodes;

import 'registry.dart';

/// Builds the root container with the host overrides required by Studio.
///
/// This is the process-level bridge for plugin providers that consume
/// capability-neutral catalog and definition projections.
ProviderContainer createStudioBootstrapContainer() {
  return ProviderContainer(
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
            for (final entry in entries)
              bpmn_host.BpmnComponentCatalogEntry(
                id: entry.id,
                version: entry.version,
                kind: entry.kind,
                displayName: entry.displayName,
                uiHints: entry.uiHints,
              ),
          ];
        },
      ),
      bpmn_host.agentChoicesProvider.overrideWith(
        (ref) async {
          final definitions = await ref
              .watch(repositoryProvider)
              .listDefinitions(DefinitionKind.agent);
          return [
            for (final definition in definitions)
              bpmn_host.BpmnAgentChoice(
                id: definition.id,
                label: definition.name,
              ),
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
}
