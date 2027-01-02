import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/provisioning/provisioning_models.dart';
import 'package:wayang_studio/provisioning/provisioning_plan_resolver.dart';

void main() {
  const resolver = ProvisioningPlanResolver();

  test('local standalone always places Iket after the Wayang API', () {
    final plan = resolver.resolve(ProvisioningSelection(
      profile: DeploymentProfile.localStandalone,
      capabilities: const {},
    ));

    expect(
      plan.components.map((component) => component.id),
      ['wayang-api', 'iket-gateway'],
    );
    expect(plan.requiresRemoteEndpoint, isFalse);
    expect(plan.components.last.dependencies, ['wayang-api']);
  });

  test('agent and integration capabilities add only their runtimes', () {
    final plan = resolver.resolve(ProvisioningSelection(
      profile: DeploymentProfile.dockerCompose,
      capabilities: {
        WorkspaceCapability.agentBuilder,
        WorkspaceCapability.integration,
      },
    ));

    expect(
      plan.components.map((component) => component.id),
      [
        'wayang-api',
        'andalus-agent-runtime',
        'camel-integration-runtime',
        'iket-gateway',
      ],
    );
    expect(
      plan.components.every((component) => component.dependencies.every(
            (dependency) =>
                plan.components.indexWhere((item) => item.id == dependency) <
                plan.components.indexOf(component),
          )),
      isTrue,
    );
  });

  test('Gamelan is included only when durable workflow execution is selected',
      () {
    final designOnly = resolver.resolve(ProvisioningSelection(
      profile: DeploymentProfile.localStandalone,
      capabilities: {WorkspaceCapability.processAndDecisions},
    ));
    final durable = resolver.resolve(ProvisioningSelection(
      profile: DeploymentProfile.localStandalone,
      capabilities: {WorkspaceCapability.processAndDecisions},
      durableWorkflowExecution: true,
    ));

    expect(
      designOnly.components.any(
        (component) => component.kind == ComponentKind.gamelanWorkflowRuntime,
      ),
      isFalse,
    );
    expect(
      durable.components.any(
        (component) => component.kind == ComponentKind.gamelanWorkflowRuntime,
      ),
      isTrue,
    );
  });

  test('existing environment profile does not provision local services', () {
    final plan = resolver.resolve(ProvisioningSelection(
      profile: DeploymentProfile.existingEnvironment,
      capabilities: {
        WorkspaceCapability.agentBuilder,
        WorkspaceCapability.integration,
      },
      durableWorkflowExecution: true,
    ));

    expect(plan.components, isEmpty);
    expect(plan.requiresRemoteEndpoint, isTrue);
  });

  test('component and dependency collections are immutable', () {
    final plan = resolver.resolve(ProvisioningSelection(
      profile: DeploymentProfile.localStandalone,
      capabilities: const {},
    ));

    expect(
      () => plan.components.add(plan.components.first),
      throwsUnsupportedError,
    );
    expect(
      () => plan.components.first.dependencies.add('untrusted'),
      throwsUnsupportedError,
    );
  });
}
