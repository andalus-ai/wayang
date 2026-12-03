/// Stepping through the nodes a run executed, in order. Pure so it is testable without a widget.
class DebugSteps {
  const DebugSteps(this.executed, [this.index = -1]);

  /// Nodes that did real work, in the order they ran.
  final List<String> executed;

  /// The step shown, or -1 for "the whole path".
  final int index;

  bool get all => index < 0 || executed.isEmpty;
  int get length => executed.length;

  /// The node to look at now, or null when showing the whole path.
  String? get current => all ? null : executed[index.clamp(0, executed.length - 1)];

  /// Nodes to mark on the canvas: the whole path, or everything up to and including the current step.
  Set<String> get marked => all ? executed.toSet() : executed.sublist(0, index.clamp(0, executed.length - 1) + 1).toSet();

  DebugSteps next() => executed.isEmpty ? this : DebugSteps(executed, all ? 0 : (index + 1).clamp(0, executed.length - 1));
  DebugSteps previous() => executed.isEmpty ? this : DebugSteps(executed, all ? executed.length - 1 : (index - 1).clamp(0, executed.length - 1));
  DebugSteps showAll() => DebugSteps(executed);

  /// On the last step (the whole-path view does not count: playback from there starts at the first step).
  bool get atEnd => !all && index >= executed.length - 1;

  /// The first step, for playing a finished run again.
  DebugSteps restarted() => executed.isEmpty ? this : DebugSteps(executed, 0);

  /// What one playback tick moves to, or null when there is nowhere left to go (playback then stops). A live run that adds nodes
  /// later simply lets the next tick move on, if the person presses play again.
  DebugSteps? tick() => executed.isEmpty || atEnd ? null : next();

  /// What pressing play starts from: the first step when nothing is selected or the run was played to its end, else where it is.
  DebugSteps forPlay() => all || atEnd ? restarted() : this;

  /// The same position over a longer path (a live run adds nodes); a finished position is kept, "all" stays "all".
  DebugSteps withExecuted(List<String> now) => DebugSteps(now, all ? -1 : index.clamp(0, now.isEmpty ? 0 : now.length - 1));
}

/// How fast playback steps through a run.
enum PlaybackSpeed {
  slow('0.5×', Duration(milliseconds: 1600)),
  normal('1×', Duration(milliseconds: 800)),
  fast('2×', Duration(milliseconds: 400));

  const PlaybackSpeed(this.label, this.interval);
  final String label;

  /// Time between two steps.
  final Duration interval;

  /// The next speed, wrapping from the fastest to the slowest.
  PlaybackSpeed get next => PlaybackSpeed.values[(index + 1) % PlaybackSpeed.values.length];
}
