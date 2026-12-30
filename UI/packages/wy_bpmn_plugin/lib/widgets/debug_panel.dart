import 'dart:async';
import 'dart:convert';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wds/components/badge.dart';
import 'package:wds/wds.dart' show WdsPanelSectionLabel;
import 'package:wy_core/theme/theme.dart';

import '../bpmn_debug.dart';
import '../debug_steps.dart';
import '../provider/bpmn_provider.dart';
import '../provider/debug_provider.dart';

/// Maps persisted run lifecycle states to presentation-only WDS badge tones.
/// Keep this mapping in the BPMN feature: WDS does not own runtime semantics.
WdsBadgeTone bpmnRunStatusTone(BpmnRunStatus status) => switch (status) {
  BpmnRunStatus.running => WdsBadgeTone.info,
  BpmnRunStatus.waiting => WdsBadgeTone.warning,
  BpmnRunStatus.completed => WdsBadgeTone.success,
  BpmnRunStatus.failed => WdsBadgeTone.danger,
  BpmnRunStatus.cancelled => WdsBadgeTone.neutral,
};

/// Maps draft test-run wire statuses to presentation-only WDS badge tones.
/// Unknown values remain neutral rather than being presented as successful.
WdsBadgeTone bpmnTestStatusTone(String status) =>
    switch (status.toUpperCase()) {
      'FAILED' => WdsBadgeTone.danger,
      'WAITING' => WdsBadgeTone.warning,
      'COMPLETED' || 'SUCCEEDED' => WdsBadgeTone.success,
      _ => WdsBadgeTone.neutral,
    };

/// Read-only debug dock: pick a run of this process, step through the nodes it executed (the canvas follows), and watch its variables and
/// live events. It changes nothing on the server and nothing in the diagram.
class BpmnDebugPanel extends ConsumerStatefulWidget {
  const BpmnDebugPanel({super.key, required this.processId});
  final String processId;

  @override
  ConsumerState<BpmnDebugPanel> createState() => _BpmnDebugPanelState();
}

class _BpmnDebugPanelState extends ConsumerState<BpmnDebugPanel> {
  DebugSteps _steps = const DebugSteps([]);

  /// Playback: a timer that moves to the next executed node while [_playing]. Anything the person does by hand pauses it.
  Timer? _timer;
  bool _playing = false;
  PlaybackSpeed _speed = PlaybackSpeed.normal;

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  void _pause() {
    _timer?.cancel();
    _timer = null;
    if (_playing && mounted) setState(() => _playing = false);
  }

  void _play() {
    final start = _steps.forPlay();
    if (start.length == 0) return;
    _timer?.cancel();
    setState(() => _playing = true);
    _apply(start);
    _timer = Timer.periodic(_speed.interval, (_) {
      final next = _steps.tick();
      if (next == null) {
        _pause();
      } else {
        _apply(next);
        if (next.atEnd) _pause();
      }
    });
  }

  void _setSpeed() {
    setState(() => _speed = _speed.next);
    if (_playing) _play();
  }

  /// A step the person asked for: playback stops, then the canvas moves.
  void _manual(DebugSteps steps) {
    _pause();
    _apply(steps);
  }

  void _apply(DebugSteps steps) {
    setState(() => _steps = steps);
    final controller = ref.read(bpmnControllerProvider.notifier);
    controller.setHighlight(steps.marked);
    final cur = steps.current;
    if (cur != null) controller.selectNode(cur);
  }

  @override
  Widget build(BuildContext context) {
    final runId = ref.watch(bpmnDebugRunIdProvider(widget.processId));
    final runs = ref.watch(processRunsProvider(widget.processId));
    final test = ref.watch(bpmnTestRunProvider(widget.processId));
    return Container(
      height: 280,
      decoration: const BoxDecoration(
        color: AppColors.darkSurface,
        border: Border(top: BorderSide(color: AppColors.darkBorder)),
      ),
      padding: const EdgeInsets.fromLTRB(16, 8, 16, 8),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const Icon(
                Icons.bug_report_outlined,
                size: 16,
                color: AppColors.textSecondaryDark,
              ),
              const SizedBox(width: 8),
              const Text(
                'Debug',
                style: TextStyle(fontWeight: FontWeight.w700, fontSize: 13),
              ),
              const SizedBox(width: 14),
              if (test != null) ...[
                const WdsBadge(
                  label: 'Test run · not stored',
                  tone: WdsBadgeTone.warning,
                  dense: true,
                ),
                TextButton(
                  key: const ValueKey('debug-back-to-runs'),
                  onPressed: _leaveTest,
                  child: const Text('Back to runs'),
                ),
              ] else
                runs.when(
                  loading: () => const SizedBox(
                    width: 14,
                    height: 14,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  ),
                  error: (e, _) => Text(
                    e.toString(),
                    style: const TextStyle(
                      color: AppColors.danger,
                      fontSize: 12,
                    ),
                  ),
                  data: (items) => items.isEmpty
                      ? const Text(
                          'No runs of this process yet.',
                          style: TextStyle(fontSize: 12),
                        )
                      : DropdownButton<String>(
                          value: items.any((r) => r.id == runId) ? runId : null,
                          hint: const Text(
                            'Pick a run',
                            style: TextStyle(fontSize: 12.5),
                          ),
                          underline: const SizedBox.shrink(),
                          dropdownColor: AppColors.darkSurfaceRaised,
                          style: const TextStyle(
                            fontSize: 12.5,
                            color: AppColors.textPrimaryDark,
                          ),
                          items: [
                            for (final r in items)
                              DropdownMenuItem(
                                value: r.id,
                                child: Text(
                                  '${r.id.length > 10 ? r.id.substring(0, 10) : r.id}  v${r.version}  ${r.status.name}',
                                ),
                              ),
                          ],
                          onChanged: (v) {
                            _pause();
                            setState(() {
                            });
                            ref.read(bpmnDebugRunIdProvider(widget.processId).notifier).state = v;
                            _apply(const DebugSteps([]));
                          },
                        ),
                ),
              if (test == null)
                IconButton(
                  tooltip: 'Refresh runs',
                  icon: const Icon(Icons.refresh_rounded, size: 16),
                  onPressed: () =>
                      ref.invalidate(processRunsProvider(widget.processId)),
                ),
              const Spacer(),
              IconButton(
                tooltip: 'Close debug',
                icon: const Icon(Icons.close_rounded, size: 16),
                onPressed: () {
                  _pause();
                  ref.read(bpmnDebugOpenProvider.notifier).state = false;
                  ref
                      .read(bpmnControllerProvider.notifier)
                      .setHighlight(const {});
                },
              ),
            ],
          ),
          const SizedBox(height: 4),
          Expanded(
            child: test != null
                ? _testBody(test)
                : runId == null
                ? const Text(
                    'Pick a run to step through the path it took.',
                    style: TextStyle(fontSize: 12),
                  )
                : _body(runId),
          ),
        ],
      ),
    );
  }

  Widget _body(String runId) {
    final run = ref.watch(runDetailProvider(runId));
    final events = ref.watch(runEventsProvider(runId));
    return run.when(
      loading: () => const Center(
        child: CircularProgressIndicator(strokeWidth: 2),
      ),
      error: (error, _) => Center(
        child: Text('Unable to load run: $error'),
      ),
      data: (snapshot) {
        _syncExecuted(snapshot.executedNodes);
        final liveEvents = events.valueOrNull ?? const <BpmnRunEvent>[];
        return _layout(
          statusBadge: WdsBadge(
            label: snapshot.status.name,
            tone: bpmnRunStatusTone(snapshot.status),
            dense: true,
          ),
          title: '${snapshot.processId} v${snapshot.version}',
          error: snapshot.error,
          waiting: [
            for (final task in snapshot.waiting)
              '${task.kind}: ${task.title ?? task.messageName ?? task.nodeId}',
          ],
          outputsOf: (node) =>
              nodeOutputs(snapshot.variables, node, nodeIds: _steps.executed),
          variables: snapshot.variables,
          right: [
            const WdsPanelSectionLabel(
              'Live events (click a node to select it)',
            ),
            if (events.isLoading && liveEvents.isEmpty)
              const Text('Connecting to run events…',
                  style: TextStyle(fontSize: 12)),
            if (events.hasError)
              Text('Event stream unavailable: ${events.error}',
                  style: const TextStyle(fontSize: 12)),
            if (liveEvents.isEmpty && !events.isLoading && !events.hasError)
              const Text('Waiting for events…',
                  style: TextStyle(fontSize: 12)),
            for (final event in liveEvents.reversed.take(60))
              InkWell(
                onTap: event.nodeId == null
                    ? null
                    : () => ref
                        .read(bpmnControllerProvider.notifier)
                        .selectNode(event.nodeId!),
                child: Padding(
                  padding: const EdgeInsets.symmetric(vertical: 1),
                  child: Text(
                    '${event.time == null ? '' : event.time!.toLocal().toString()}  ${event.type}${event.nodeId == null ? '' : '  ${event.nodeId}'}',
                    style: const TextStyle(
                      fontFamily: 'monospace',
                      fontSize: 11,
                    ),
                  ),
                ),
              ),
          ],
        );
      },
    );
  }

  /// The test run in the dock: the same step controls and per-node output as a real run, with what the mocks answered instead of live events.
  Widget _testBody(BpmnTestRunResult t) {
    _syncExecuted(t.executed);
    return _layout(
      statusBadge: WdsBadge(
        label: t.status.toLowerCase(),
        tone: bpmnTestStatusTone(t.status),
        dense: true,
      ),
      title: t.processId,
      error: t.error,
      waiting: [
        for (final w in t.waiting)
          '${w.kind}: ${w.title ?? w.messageName ?? w.nodeId} (parked: give it outputs to carry on)',
      ],
      outputsOf: (node) => t.outputsOf(node),
      variables: t.variables,
      right: [
        const WdsPanelSectionLabel('Answered by mocks'),
        if (t.calls.isEmpty)
          const Text(
            'No connector or agent was called.',
            style: TextStyle(fontSize: 12),
          ),
        for (final c in t.calls)
          Padding(
            padding: const EdgeInsets.only(bottom: 6),
            child: SelectableText(
              '${c.kind} ${c.name}\n${const JsonEncoder.withIndent('  ').convert({if (c.config.isNotEmpty) 'config': c.config, 'inputs': c.inputs})}',
              style: const TextStyle(fontFamily: 'monospace', fontSize: 11),
            ),
          ),
        if (t.callsTruncated || t.stepsTruncated)
          const Text(
            'Some steps or calls were left out (too many).',
            style: TextStyle(fontSize: 12),
          ),
        for (final n in t.notes)
          Padding(
            padding: const EdgeInsets.only(top: 4),
            child: Text(n, style: const TextStyle(fontSize: 11.5)),
          ),
      ],
    );
  }

  /// Re-reads the executed nodes into the stepper when they changed (a live run adds nodes; a new test run replaces them).
  void _syncExecuted(List<String> executed) {
    if (_steps.executed.length != executed.length ||
        !_sameList(_steps.executed, executed)) {
      final next = _steps.withExecuted(executed);
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _apply(next);
      });
    }
  }

  void _leaveTest() {
    _pause();
    ref.read(bpmnTestRunProvider(widget.processId).notifier).state = null;
    _apply(const DebugSteps([]));
  }

  Widget _layout({
    required Widget statusBadge,
    required String title,
    required String? error,
    required List<String> waiting,
    required Map<String, dynamic> Function(String node) outputsOf,
    required Map<String, dynamic> variables,
    required List<Widget> right,
  }) {
    final cur = _steps.current;
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        SizedBox(
          width: 280,
          child: ListView(
            children: [
              Row(
                children: [
                  statusBadge,
                  const SizedBox(width: 8),
                  Text(title, style: Theme.of(context).textTheme.bodySmall),
                ],
              ),
              if (error != null)
                Padding(
                  padding: const EdgeInsets.only(top: 6),
                  child: Text(
                    error,
                    style: const TextStyle(
                      color: AppColors.danger,
                      fontSize: 12,
                    ),
                  ),
                ),
              const SizedBox(height: 8),
              Wrap(
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  IconButton(
                    tooltip: 'Previous step',
                    icon: const Icon(Icons.skip_previous_rounded, size: 18),
                    onPressed: _steps.length == 0
                        ? null
                        : () => _manual(_steps.previous()),
                  ),
                  IconButton(
                    key: const ValueKey('debug-play'),
                    tooltip: _playing ? 'Pause' : 'Play the run step by step',
                    icon: Icon(
                      _playing ? Icons.pause_rounded : Icons.play_arrow_rounded,
                      size: 18,
                    ),
                    onPressed: _steps.length == 0
                        ? null
                        : (_playing ? _pause : _play),
                  ),
                  IconButton(
                    tooltip: 'Next step',
                    icon: const Icon(Icons.skip_next_rounded, size: 18),
                    onPressed: _steps.length == 0
                        ? null
                        : () => _manual(_steps.next()),
                  ),
                  TextButton(
                    key: const ValueKey('debug-speed'),
                    onPressed: _steps.length == 0 ? null : _setSpeed,
                    child: Text(_speed.label),
                  ),
                  TextButton(
                    onPressed: _steps.length == 0 || _steps.all
                        ? null
                        : () => _manual(_steps.showAll()),
                    child: const Text('Whole path'),
                  ),
                ],
              ),
              Text(
                _steps.length == 0
                    ? 'No node has run yet.'
                    : (cur == null
                          ? '${_steps.length} steps (whole path)'
                          : 'Step ${_steps.index + 1} of ${_steps.length}: $cur'),
                style: const TextStyle(fontSize: 12),
              ),
              if (waiting.isNotEmpty) ...[
                const SizedBox(height: 8),
                const WdsPanelSectionLabel('Waiting on'),
                for (final w in waiting)
                  Text(w, style: const TextStyle(fontSize: 12)),
              ],
            ],
          ),
        ),
        const SizedBox(width: 14),
        Expanded(
          child: ListView(
            children: [
              if (cur != null) ...[
                WdsPanelSectionLabel('Output of $cur'),
                Builder(
                  builder: (_) {
                    final out = outputsOf(cur);
                    return out.isEmpty
                        ? const Text(
                            'This node stored no output.',
                            key: ValueKey('debug-node-no-output'),
                            style: TextStyle(fontSize: 12),
                          )
                        : SelectableText(
                            const JsonEncoder.withIndent('  ').convert(out),
                            key: const ValueKey('debug-node-output'),
                            style: const TextStyle(
                              fontFamily: 'monospace',
                              fontSize: 11,
                            ),
                          );
                  },
                ),
                const SizedBox(height: 10),
              ],
              const WdsPanelSectionLabel('All variables'),
              SelectableText(
                const JsonEncoder.withIndent('  ').convert(variables),
                style: const TextStyle(fontFamily: 'monospace', fontSize: 11),
              ),
            ],
          ),
        ),
        const SizedBox(width: 14),
        Expanded(child: ListView(children: right)),
      ],
    );
  }

  static bool _sameList(List<String> a, List<String> b) {
    if (a.length != b.length) return false;
    for (var i = 0; i < a.length; i++) {
      if (a[i] != b[i]) return false;
    }
    return true;
  }
}
