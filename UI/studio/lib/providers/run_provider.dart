import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/legacy.dart';
import 'package:wy_feedback_plugin/feedback/feedback_model.dart';

import '../features/runs/core/run_view.dart';
import '../features/runs/core/task_view.dart';
import 'repository_provider.dart';

/// Recent executions and pending human/timer/message work for the Compose overview.
final runsProvider = FutureProvider.autoDispose<List<RunView>>((ref) {
  return ref.watch(repositoryProvider).listRuns(limit: 50);
});

final tasksProvider = FutureProvider.autoDispose<List<TaskView>>((ref) {
  return ref.watch(repositoryProvider).listTasks(limit: 100);
});

/// Run selected from dashboard activity or the Runs explorer.
final selectedRunIdProvider = StateProvider<String?>((ref) => null);

/// The last error the app caught itself (null until one happens, or after it was reported or dismissed). Never sent without the person's say.
final lastErrorProvider = StateProvider<CapturedError?>((ref) => null);

/// A process another screen wants started: the Runs screen opens its start dialog with this process chosen, then clears it.
final startRunRequestProvider = StateProvider<String?>((ref) => null);

/// An error caught by the app itself, kept until the person decides to report it. Nothing is sent automatically.
class CapturedError {
  const CapturedError(
      {required this.message, required this.stack, required this.at});

  factory CapturedError.of(Object error, StackTrace? stack, {DateTime? at}) =>
      CapturedError(
        message: _clip('$error', feedbackMaxValue),
        stack: _clip(stack?.toString() ?? '', feedbackMaxStack),
        at: at ?? DateTime.now(),
      );

  final String message;
  final String stack;
  final DateTime at;
}

String _clip(String value, int max) =>
    value.length <= max ? value : value.substring(0, max);
