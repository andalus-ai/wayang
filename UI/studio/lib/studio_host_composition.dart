import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'package:wy_feedback_plugin/feedback/feedback_host.dart';
import 'package:wy_internal_plugin/channels/channels_host.dart';
import 'package:wy_agent_plugin/mcp/mcp_host.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_repository_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_catalog_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_lifecycle_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_debug_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_run_launch_provider.dart';
import 'package:wy_bpmn_plugin/bpmn_node_test.dart';
import 'package:wy_bpmn_plugin/bpmn_openapi.dart';
import 'package:wy_bpmn_plugin/bpmn_soap.dart';
import 'package:wy_dmn_plugin/provider/dmn_repository_provider.dart';
import 'package:wy_dmn_plugin/provider/dmn_catalog_provider.dart';
import 'package:wy_dmn_plugin/provider/dmn_evaluation_provider.dart';
import 'package:wy_dmn_plugin/provider/dmn_excel_file_provider.dart';
import 'package:wy_dmn_plugin/provider/dmn_file_exchange_provider.dart';

import 'features/channels/studio_channels_host.dart';
import 'package:wy_feedback_plugin/studio_feedback_host.dart';
import 'package:wy_agent_plugin/mcp/studio_mcp_host.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_repository_adapter.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_catalog_adapter.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_lifecycle_adapter.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_debug_adapter.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_run_launch_adapter.dart';
import 'package:wy_studio_runs/runs/execute_run_provider.dart';
import 'package:wy_studio_core/providers/navigation_provider.dart';
import 'package:wy_studio_core/providers/run_provider.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_node_test_adapter.dart';
import 'package:wy_bpmn_plugin/studio_bpmn_discovery_adapters.dart';
import 'package:wy_dmn_plugin/studio_dmn_repository_adapter.dart';
import 'package:wy_dmn_plugin/studio_dmn_catalog_adapter.dart';
import 'package:wy_dmn_plugin/studio_dmn_evaluation_adapter.dart';
import 'package:wy_dmn_plugin/studio_dmn_excel_file_adapter.dart';
import 'package:wy_dmn_plugin/studio_dmn_file_exchange_adapter.dart';
import 'features/projects/provider/project_provider.dart';
import 'package:wy_studio_core/providers/api_config_provider.dart';
import 'package:wy_studio_core/providers/repository_provider.dart';

/// The complete set of feature host adapters supplied by the Studio app.
///
/// Keep this list as the single composition point for capability-owned host
/// contracts. Plugins define interfaces and DTOs; Studio owns these adapters
/// and supplies them in the ProviderScope that contains the application UI.
studioHostOverrides({
  void Function()? onCapturedErrorReported,
}) =>
    [
      feedbackHostProvider.overrideWith(
        (providerRef) => StudioFeedbackHost(
          providerRef,
          onCapturedErrorReported: onCapturedErrorReported,
        ),
      ),
      channelsHostProvider.overrideWith(
        (providerRef) => StudioChannelsHost(providerRef),
      ),
      mcpHostProvider.overrideWith(
        (providerRef) => StudioMcpHost(providerRef),
      ),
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
      dmnCatalogPortProvider.overrideWith(
        (providerRef) => StudioDmnCatalogAdapter(
          providerRef.watch(repositoryProvider),
          projectId: providerRef.watch(activeProjectIdProvider),
        ),
      ),
      dmnExcelFilePortProvider.overrideWith(
        (providerRef) => StudioDmnExcelFileAdapter(),
      ),
      dmnEvaluationPortProvider.overrideWith(
        (providerRef) => StudioDmnEvaluationAdapter(
          providerRef.watch(repositoryProvider),
        ),
      ),
      dmnFileExchangePortProvider.overrideWith(
        (providerRef) => StudioDmnFileExchangeAdapter(),
      ),
      dmnRepositoryPortProvider.overrideWith(
        (providerRef) => StudioDmnRepositoryAdapter(
          providerRef.watch(repositoryProvider),
        ),
      ),
    ];
