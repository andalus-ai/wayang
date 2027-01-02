import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_repository_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_catalog_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_lifecycle_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_debug_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_run_launch_provider.dart';
import 'package:wy_bpmn_plugin/bpmn_node_test.dart';
import 'package:wy_bpmn_plugin/bpmn_openapi.dart';
import 'package:wy_bpmn_plugin/bpmn_soap.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_repository_adapter.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_catalog_adapter.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_lifecycle_adapter.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_debug_adapter.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_run_launch_adapter.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_node_test_adapter.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_discovery_adapters.dart';
import 'package:wy_studio_runs/runs/execute_run_provider.dart';
import 'package:wy_studio_core/providers/navigation_provider.dart';
import 'package:wy_studio_core/providers/run_provider.dart';
import 'package:wy_studio_core/providers/api_config_provider.dart';
import 'package:wy_studio_core/providers/repository_provider.dart';

import '../features/projects/provider/project_provider.dart';

/// Studio adapters for the BPMN capability's host ports.
bpmnHostOverrides() => [
      bpmnCatalogPortProvider.overrideWith(
        (providerRef) => StudioBpmnCatalogAdapter(
          providerRef.watch(repositoryProvider),
          projectId: providerRef.watch(activeProjectIdProvider),
        ),
      ),
      bpmnActiveProjectIdProvider.overrideWith(
        (providerRef) => providerRef.watch(activeProjectIdProvider),
      ),
      bpmnLifecyclePortProvider.overrideWith(
        (providerRef) => StudioBpmnLifecycleAdapter(
          providerRef.watch(repositoryProvider),
        ),
      ),
      bpmnRepositoryPortProvider.overrideWith(
        (providerRef) => StudioBpmnRepositoryAdapter(
          providerRef.watch(repositoryProvider),
        ),
      ),
      bpmnRunLaunchPortProvider.overrideWith((providerRef) {
        final canStartRun = providerRef
            .watch(executesProvider)
            .maybeWhen(data: (value) => value, orElse: () => false);
        return StudioBpmnRunLaunchAdapter(
          canStartRun: canStartRun,
          onRequestStartRun: (processId) {
            providerRef.read(startRunRequestProvider.notifier).state =
                processId;
            providerRef.read(selectedNavKeyProvider.notifier).state = 'runs';
          },
        );
      }),
      bpmnDebugPortProvider.overrideWith(
        (providerRef) => StudioBpmnDebugAdapter(
          repository: providerRef.watch(repositoryProvider),
          config: providerRef.watch(apiConfigProvider),
        ),
      ),
      bpmnNodeTestPortProvider.overrideWith(
        (providerRef) => StudioBpmnNodeTestAdapter(
          providerRef.watch(repositoryProvider),
        ),
      ),
      bpmnOpenApiDiscoveryPortProvider.overrideWith(
        (providerRef) => StudioBpmnOpenApiDiscoveryAdapter(
          providerRef.watch(repositoryProvider),
        ),
      ),
      bpmnSoapDiscoveryPortProvider.overrideWith(
        (providerRef) => StudioBpmnSoapDiscoveryAdapter(
          providerRef.watch(repositoryProvider),
        ),
      ),
    ];
