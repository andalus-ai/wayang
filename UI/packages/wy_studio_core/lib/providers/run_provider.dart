import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/legacy.dart';
import 'package:wy_feedback_plugin/feedback/feedback_host.dart';
import 'package:wy_feedback_plugin/feedback/feedback_model.dart';

import 'package:wy_studio_runs/runs/core/run_view.dart';
import 'package:wy_studio_runs/runs/core/task_view.dart';
import 'repository_provider.dart';

/// Recent executions and pending human/timer/message work for the overview.
final runsProvider = FutureProvider.autoDispose<List<RunView>>((ref) {
  return ref.watch(repositoryProvider).listRuns(limit: 50);
});

final tasksProvider = FutureProvider.autoDispose<List<TaskView>>((ref) {
  return ref.watch(repositoryProvider).listTasks(limit: 100);
});

/// Run selected from dashboard activity or the Runs explorer.
final selectedRunIdProvider = StateProvider<String?>((ref) => null);

/// The last error the app caught itself. It is offered for review and is never sent automatically.
final lastErrorProvider = StateProvider<FeedbackCapturedError?>((ref) => null);

/// A process another screen wants started: the Runs screen opens its start dialog with this process chosen.
final startRunRequestProvider = StateProvider<String?>((ref) => null);

FeedbackCapturedError captureError(Object error, StackTrace? stack) {
  String clip(String value, int max) =>
      value.length <= max ? value : value.substring(0, max);
  return FeedbackCapturedError(
    message: clip('$error', feedbackMaxValue),
    stack: clip(stack?.toString() ?? '', feedbackMaxStack),
  );
}
