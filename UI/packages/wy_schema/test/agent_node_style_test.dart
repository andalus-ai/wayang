import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_model.dart';
import 'package:wy_definition/agent_blueprint/agent_node_style.dart';

void main() {
  test('every capability family has a stable identity and silhouette', () {
    for (final kind in AgentNodeKind.values) {
      expect(AgentNodeStyle.iconFor(kind), isA<IconData>());
      expect(AgentNodeStyle.familyLabel(kind), isNotEmpty);
      expect(AgentNodeStyle.cornerRadius(kind), greaterThan(0));
    }
    expect(AgentNodeStyle.familyLabel(AgentNodeKind.agent), 'Identity');
    expect(AgentNodeStyle.familyLabel(AgentNodeKind.model), 'Reasoning');
    expect(AgentNodeStyle.familyLabel(AgentNodeKind.tool), 'Action');
    expect(AgentNodeStyle.familyLabel(AgentNodeKind.skill), 'Skill');
    expect(AgentNodeStyle.familyLabel(AgentNodeKind.guardrails), 'Trust');
  });

  test('family accents adapt to the active light and dark color schemes', () {
    final light = ColorScheme.light();
    final dark = ColorScheme.dark();
    for (final kind in AgentNodeKind.values) {
      expect(
        AgentNodeStyle.accentFor(kind, light),
        isNot(AgentNodeStyle.accentFor(kind, dark)),
      );
    }
  });

  test('authoring statuses remain distinct from validation failures', () {
    final colors = ColorScheme.light();
    expect(
      AgentNodeStyle.statusColor(AgentNodeStatus.configured, colors),
      colors.primary,
    );
    expect(
      AgentNodeStyle.statusColor(AgentNodeStatus.needsConfiguration, colors),
      colors.tertiary,
    );
    expect(
      AgentNodeStyle.statusColor(AgentNodeStatus.optional, colors),
      colors.onSurfaceVariant,
    );
    expect(
      AgentNodeStyle.statusIcon(AgentNodeStatus.needsConfiguration),
      Icons.build_circle_outlined,
    );
  });
}
