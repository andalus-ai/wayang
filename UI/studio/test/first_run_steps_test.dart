import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/studio/studio_helper.dart';
import 'package:wayang_studio/features/studio/studio_modes.dart';

void main() {
  test('process mode guides connection, process creation, and first run', () {
    final steps = firstRunStepsFor(
      StudioMode.process,
      connected: true,
      processes: 0,
      agents: 0,
      pipelines: 0,
      runs: 0,
    );

    expect(steps.map((step) => step.done), [true, false, false]);
    expect(steps.map((step) => step.navKey), ['settings', 'bpmn', 'runs']);
    expect(steps[1].title, 'Design a process');
  });

  test('agent and integration modes guide creation of their own artifact', () {
    final agent = firstRunStepsFor(
      StudioMode.agent,
      connected: false,
      processes: 0,
      agents: 0,
      pipelines: 0,
      runs: 0,
    );
    final integration = firstRunStepsFor(
      StudioMode.integration,
      connected: true,
      processes: 0,
      agents: 0,
      pipelines: 0,
      runs: 0,
    );

    expect(agent.map((step) => step.navKey), ['settings', 'agents', 'runs']);
    expect(integration.map((step) => step.navKey),
        ['settings', 'pipelines', 'runs']);
    expect(agent.first.done, isFalse);
    expect(integration.first.done, isTrue);
  });

  test('completed setup hides the guide', () {
    expect(
      firstRunStepsFor(
        StudioMode.agent,
        connected: true,
        processes: 0,
        agents: 1,
        pipelines: 0,
        runs: 1,
      ),
      isEmpty,
    );
  });

  test('design-only servers omit the execution step', () {
    final steps = firstRunStepsFor(
      StudioMode.process,
      connected: true,
      processes: 0,
      agents: 0,
      pipelines: 0,
      runs: 0,
      executes: false,
    );

    expect(steps.map((step) => step.navKey), ['settings', 'bpmn']);
    expect(
      firstRunStepsFor(
        StudioMode.process,
        connected: true,
        processes: 1,
        agents: 0,
        pipelines: 0,
        runs: 0,
        executes: false,
      ),
      isEmpty,
    );
  });
}
