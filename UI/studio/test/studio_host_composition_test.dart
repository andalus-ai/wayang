import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_feedback_plugin/feedback/feedback_host.dart';
import 'package:wy_internal_plugin/channels/channels_host.dart';
import 'package:wy_agent_plugin/mcp/mcp_host.dart';
import 'package:wy_bpmn_plugin/bpmn_repository.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_run_launch_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_repository_provider.dart';
import 'package:wy_dmn_plugin/provider/dmn_evaluation_provider.dart';
import 'package:wy_dmn_plugin/provider/dmn_excel_file_provider.dart';
import 'package:wy_dmn_plugin/provider/dmn_file_exchange_provider.dart';

import 'package:wayang_studio/features/channels/studio_channels_host.dart';
import 'package:wayang_studio/features/feedback/studio_feedback_host.dart';
import 'package:wayang_studio/features/mcp/studio_mcp_host.dart';
import 'package:wayang_studio/features/studio/studio_bpmn_repository_adapter.dart';
import 'package:wayang_studio/features/studio/studio_bpmn_run_launch_adapter.dart';
import 'package:wayang_studio/features/studio/studio_dmn_evaluation_adapter.dart';
import 'package:wayang_studio/features/studio/studio_dmn_excel_file_adapter.dart';
import 'package:wayang_studio/features/studio/studio_dmn_file_exchange_adapter.dart';
import 'package:wayang_studio/studio_host_composition.dart';

void main() {
  group('Studio host composition', () {
    test('supplies every feature host contract from the Studio composition',
        () {
      final container = ProviderContainer(overrides: studioHostOverrides());
      addTearDown(container.dispose);

      expect(container.read(feedbackHostProvider), isA<StudioFeedbackHost>());
      expect(container.read(channelsHostProvider), isA<StudioChannelsHost>());
      expect(container.read(mcpHostProvider), isA<StudioMcpHost>());
      expect(container.read(bpmnRepositoryPortProvider),
          isA<StudioBpmnRepositoryAdapter>());
      expect(container.read(bpmnRunLaunchPortProvider),
          isA<StudioBpmnRunLaunchAdapter>());
      expect(container.read(dmnEvaluationPortProvider),
          isA<StudioDmnEvaluationAdapter>());
      expect(container.read(dmnExcelFilePortProvider),
          isA<StudioDmnExcelFileAdapter>());
      expect(container.read(dmnFileExchangePortProvider),
          isA<StudioDmnFileExchangeAdapter>());
    });

    test('forwards the captured-error callback to the feedback adapter', () {
      var reported = false;
      final container = ProviderContainer(
        overrides: studioHostOverrides(
          onCapturedErrorReported: () => reported = true,
        ),
      );
      addTearDown(container.dispose);

      container.read(feedbackHostProvider).clearCapturedError();

      expect(reported, isTrue);
    });

    test('feature host contracts remain independently typed', () {
      final container = ProviderContainer(overrides: studioHostOverrides());
      addTearDown(container.dispose);

      final FeedbackHost feedback = container.read(feedbackHostProvider);
      final ChannelsHost channels = container.read(channelsHostProvider);
      final McpHost mcp = container.read(mcpHostProvider);

      expect(feedback, isA<StudioFeedbackHost>());
      expect(channels, isA<StudioChannelsHost>());
      expect(mcp, isA<StudioMcpHost>());
      expect(container.read(bpmnRepositoryPortProvider),
          isA<BpmnRepositoryPort>());
      expect(container.read(dmnEvaluationPortProvider),
          isA<StudioDmnEvaluationAdapter>());
    });
  });
}
