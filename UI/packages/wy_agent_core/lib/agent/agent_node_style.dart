import 'package:material_ui/material_ui.dart';

import 'agent_node.dart';

/// Theme-aware visual grammar for Agent Blueprint capability families.
///
/// These styles are presentation-only. They must not imply execution order,
/// runtime health, installation, authorization or validation outcomes.
abstract final class AgentNodeStyle {
  static IconData iconFor(AgentNodeKind kind) => switch (kind) {
    AgentNodeKind.agent => Icons.hub_outlined,
    AgentNodeKind.model => Icons.psychology_outlined,
    AgentNodeKind.tool => Icons.extension_outlined,
    AgentNodeKind.skill => Icons.auto_awesome_outlined,
    AgentNodeKind.runtime => Icons.tune_rounded,
    AgentNodeKind.guardrails => Icons.shield_outlined,
  };

  static String familyLabel(AgentNodeKind kind) => switch (kind) {
    AgentNodeKind.agent => 'Identity',
    AgentNodeKind.model => 'Reasoning',
    AgentNodeKind.tool => 'Action',
    AgentNodeKind.skill => 'Skill',
    AgentNodeKind.runtime => 'Runtime',
    AgentNodeKind.guardrails => 'Trust',
  };

  static double cornerRadius(AgentNodeKind kind) => switch (kind) {
    AgentNodeKind.agent => 16,
    AgentNodeKind.model => 14,
    AgentNodeKind.tool => 10,
    AgentNodeKind.skill => 24,
    AgentNodeKind.runtime => 8,
    AgentNodeKind.guardrails => 12,
  };

  static Color accentFor(AgentNodeKind kind, ColorScheme colors) =>
      switch (kind) {
        AgentNodeKind.agent => colors.primary,
        AgentNodeKind.model => colors.tertiary,
        AgentNodeKind.tool => colors.secondary,
        AgentNodeKind.skill => colors.inversePrimary,
        AgentNodeKind.runtime => colors.outline,
        AgentNodeKind.guardrails => colors.surfaceTint,
      };

  /// "Needs setup" is an authoring hint, not a validation failure.
  static Color statusColor(AgentNodeStatus status, ColorScheme colors) =>
      switch (status) {
        AgentNodeStatus.configured => colors.primary,
        AgentNodeStatus.needsConfiguration => colors.tertiary,
        AgentNodeStatus.optional => colors.onSurfaceVariant,
      };

  static IconData statusIcon(AgentNodeStatus status) => switch (status) {
    AgentNodeStatus.configured => Icons.check_circle_outline,
    AgentNodeStatus.needsConfiguration => Icons.build_circle_outlined,
    AgentNodeStatus.optional => Icons.info_outline,
  };
}
