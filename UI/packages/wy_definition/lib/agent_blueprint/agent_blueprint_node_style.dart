import 'package:flutter/material.dart';

import 'agent_blueprint_model.dart';

/// Theme-aware visual grammar for Agent Blueprint capability families.
///
/// These styles are presentation-only. They must not imply execution order,
/// runtime health, installation, authorization or validation outcomes.
abstract final class AgentBlueprintNodeStyle {
  static IconData iconFor(AgentBlueprintNodeKind kind) => switch (kind) {
        AgentBlueprintNodeKind.agent => Icons.hub_outlined,
        AgentBlueprintNodeKind.model => Icons.psychology_outlined,
        AgentBlueprintNodeKind.tool => Icons.extension_outlined,
        AgentBlueprintNodeKind.skill => Icons.auto_awesome_outlined,
        AgentBlueprintNodeKind.runtime => Icons.tune_rounded,
        AgentBlueprintNodeKind.guardrails => Icons.shield_outlined,
      };

  static String familyLabel(AgentBlueprintNodeKind kind) => switch (kind) {
        AgentBlueprintNodeKind.agent => 'Identity',
        AgentBlueprintNodeKind.model => 'Reasoning',
        AgentBlueprintNodeKind.tool => 'Action',
        AgentBlueprintNodeKind.skill => 'Skill',
        AgentBlueprintNodeKind.runtime => 'Runtime',
        AgentBlueprintNodeKind.guardrails => 'Trust',
      };

  static double cornerRadius(AgentBlueprintNodeKind kind) => switch (kind) {
        AgentBlueprintNodeKind.agent => 16,
        AgentBlueprintNodeKind.model => 14,
        AgentBlueprintNodeKind.tool => 10,
        AgentBlueprintNodeKind.skill => 24,
        AgentBlueprintNodeKind.runtime => 8,
        AgentBlueprintNodeKind.guardrails => 12,
      };

  static Color accentFor(AgentBlueprintNodeKind kind, ColorScheme colors) =>
      switch (kind) {
        AgentBlueprintNodeKind.agent => colors.primary,
        AgentBlueprintNodeKind.model => colors.tertiary,
        AgentBlueprintNodeKind.tool => colors.secondary,
        AgentBlueprintNodeKind.skill => colors.inversePrimary,
        AgentBlueprintNodeKind.runtime => colors.outline,
        AgentBlueprintNodeKind.guardrails => colors.surfaceTint,
      };

  /// "Needs setup" is an authoring hint, not a validation failure.
  static Color statusColor(
    AgentBlueprintNodeStatus status,
    ColorScheme colors,
  ) =>
      switch (status) {
        AgentBlueprintNodeStatus.configured => colors.primary,
        AgentBlueprintNodeStatus.needsConfiguration => colors.tertiary,
        AgentBlueprintNodeStatus.optional => colors.onSurfaceVariant,
      };

  static IconData statusIcon(AgentBlueprintNodeStatus status) =>
      switch (status) {
        AgentBlueprintNodeStatus.configured => Icons.check_circle_outline,
        AgentBlueprintNodeStatus.needsConfiguration => Icons.build_circle_outlined,
        AgentBlueprintNodeStatus.optional => Icons.info_outline,
      };
}