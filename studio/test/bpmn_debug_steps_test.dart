import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/bpmn/debug_steps.dart';

void main() {
  const path = ['start', 'review', 'approve', 'end'];

  test('the whole path is marked until a step is chosen', () {
    const s = DebugSteps(path);
    expect(s.all, isTrue);
    expect(s.current, isNull);
    expect(s.marked, path.toSet());
  });

  test('next from the whole path starts at the first node, then walks to the end and stops', () {
    var s = const DebugSteps(path).next();
    expect(s.current, 'start');
    expect(s.marked, {'start'});
    s = s.next().next();
    expect(s.current, 'approve');
    expect(s.marked, {'start', 'review', 'approve'});
    s = s.next().next().next();
    expect(s.current, 'end');
  });

  test('previous from the whole path lands on the last node and stops at the first', () {
    var s = const DebugSteps(path).previous();
    expect(s.current, 'end');
    s = s.previous().previous().previous().previous();
    expect(s.current, 'start');
  });

  test('an empty path never throws', () {
    const s = DebugSteps([]);
    expect(s.next().current, isNull);
    expect(s.previous().marked, isEmpty);
  });

  test('a live run that grows keeps the position, and "all" stays "all"', () {
    final stepped = const DebugSteps(['a', 'b']).next().next();
    expect(stepped.withExecuted(['a', 'b', 'c']).current, 'b');
    expect(const DebugSteps(['a']).withExecuted(['a', 'b']).all, isTrue);
    expect(stepped.showAll().all, isTrue);
  });

  test('playback starts from the first step, steps to the end and then has nowhere to go', () {
    var s = const DebugSteps(path).forPlay();
    expect(s.current, 'start');
    final seen = <String>[s.current!];
    for (var t = s.tick(); t != null; t = s.tick()) {
      s = t;
      seen.add(s.current!);
    }
    expect(seen, path);
    expect(s.atEnd, isTrue);
    expect(s.tick(), isNull);
  });

  test('pressing play on a finished run plays it again; mid-run it carries on from where it is', () {
    final finished = const DebugSteps(path).next().next().next().next();
    expect(finished.atEnd, isTrue);
    expect(finished.forPlay().current, 'start');
    final mid = const DebugSteps(path).next().next();
    expect(mid.forPlay().current, 'review');
  });

  test('the whole-path view is not "at the end", and an empty path cannot play', () {
    expect(const DebugSteps(path).atEnd, isFalse);
    expect(const DebugSteps([]).forPlay().current, isNull);
    expect(const DebugSteps([]).tick(), isNull);
  });

  test('speeds get faster and wrap round', () {
    expect(PlaybackSpeed.slow.interval > PlaybackSpeed.normal.interval, isTrue);
    expect(PlaybackSpeed.normal.interval > PlaybackSpeed.fast.interval, isTrue);
    expect(PlaybackSpeed.slow.next, PlaybackSpeed.normal);
    expect(PlaybackSpeed.fast.next, PlaybackSpeed.slow);
  });
}
