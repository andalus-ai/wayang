import 'package:wy_feedback_plugin/feedback/feedback_host.dart';
import 'package:wy_feedback_plugin/studio_feedback_host.dart';

/// Studio's implementation of the feedback capability host contract.
feedbackHostOverrides({
  void Function()? onCapturedErrorReported,
}) =>
    [
      feedbackHostProvider.overrideWith(
        (providerRef) => StudioFeedbackHost(
          providerRef,
          onCapturedErrorReported: onCapturedErrorReported,
        ),
      ),
    ];
