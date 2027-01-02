import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'host_adapters/bpmn_host_adapters.dart' as bpmn;
import 'host_adapters/channels_host_adapters.dart' as channels;
import 'host_adapters/dmn_host_adapters.dart' as dmn;
import 'host_adapters/feedback_host_adapters.dart' as feedback;
import 'host_adapters/mcp_host_adapters.dart' as mcp;

/// The single composition point for capability-owned host contracts.
///
/// Each capability adapter set is implemented in its own module. Keep this
/// function as the explicit assembly point so the application has one
/// auditable ProviderScope override list.
studioHostOverrides({
  void Function()? onCapturedErrorReported,
}) =>
    [
      ...feedback.feedbackHostOverrides(
        onCapturedErrorReported: onCapturedErrorReported,
      ),
      ...channels.channelsHostOverrides(),
      ...mcp.mcpHostOverrides(),
      ...bpmn.bpmnHostOverrides(),
      ...dmn.dmnHostOverrides(),
    ];
