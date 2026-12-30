import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_blueprint_model.dart';
import 'package:wy_definition/agent_blueprint/agent_blueprint_node_style.dart';

void main() {
  test('every capability family has a stable identity and silhouette', () {
    for (final kind in AgentBlueprintNodeKind.values) {
      expect(AgentBlueprintNodeStyle.iconFor(kind), isA<IconData>());
      expect(AgentBlueprintNodeStyle.familyLabel(kind), isNotEmpty);
      expect(AgentBlueprintNodeStyle.cornerRadius(kind), greaterThan(0));
    }
    expect(
      AgentBlueprintNodeStyle.familyLabel(AgentBlueprintNodeKind.agent),
      'Identity',
    );
    expect(
      AgentBlueprintNodeStyle.familyLabel(AgentBlueprintNodeKind.model),
      'Reasoning',
    );
    expect(
      AgentBlueprintNodeStyle.familyLabel(AgentBlueprintNodeKind.tool),
      'Action',
    );
    expect(
      AgentBlueprintNodeStyle.familyLabel(AgentBlueprintNodeKind.skill),
      'Skill',
    );
    expect(
      AgentBlueprintNodeStyle.familyLabel(AgentBlueprintNodeKind.guardrails),
      'Trust',
    );
  });

  test('family accents adapt to the active light and dark color schemes', () {
    final light = ColorScheme.light();
    final dark = ColorScheme.dark();
    for (final kind in AgentBlueprintNodeKind.values) {
      expect(AgentBlueprintNodeStyle.accentFor(kind, light),
          isNot(AgentBlueprintNodeStyle.accentFor(kind, dark)));
    }
  });

  test('authoring statuses remain distinct from validation failures', () {
    final colors = ColorScheme.light();
    expect(
      AgentBlueprintNodeStyle.statusColor(
        AgentBlueprintNodeStatus.configured,
        colors,
      ),
      colors.primary,
    );
    expect(
      AgentBlueprintNodeStyle.statusColor(
        AgentBlueprintNodeStatus.needsConfiguration,
        colors,
      ),
      colors.tertiary,
    );
    expect(
      AgentBlueprintNodeStyle.statusColor(
        AgentBlueprintNodeStatus.optional,
        colors,
      ),
      colors.onSurfaceVariant,
    );
    expect(
      AgentBlueprintNodeStyle.statusIcon(
        AgentBlueprintNodeStatus.needsConfiguration,
      ),
      Icons.build_circle_outlined,
    );
  });
}