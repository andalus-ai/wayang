import 'dart:convert';

import 'package:flutter/material.dart';

import 'agent_blueprint_catalog_model.dart';
import 'agent_blueprint_capability_catalog.dart';
import 'agent_blueprint_inspector.dart';
import 'agent_blueprint_agent_inspector.dart';
import 'agent_blueprint_model_inspector.dart';
import 'agent_blueprint_runtime_inspector.dart';
import 'agent_blueprint_guardrails_inspector.dart';
import 'agent_blueprint_tool_inspector.dart';
import 'agent_blueprint_rag_search_inspector.dart';
import 'agent_blueprint_mcp_inspector.dart';
import 'agent_blueprint_model.dart';

/// Spatial, non-semantic overview of the currently configured agent.
///
/// Dragging changes only local presentation positions. It never writes JSON,
/// creates credentials, grants permissions or implies execution order.
class AgentBlueprintCanvas extends StatefulWidget {
  const AgentBlueprintCanvas({
    super.key,
    required this.controller,
    required this.toolCatalog,
    required this.skillCatalog,
    required this.onAddTool,
    required this.onRemoveTool,
    required this.onUpdateTool,
    required this.onUpdateToolConfig,
    required this.onUpdateAgent,
    required this.onUpdateModel,
    required this.onUpdateRuntime,
    required this.onUpdateGuardrails,
    required this.mcpServers,
    required this.onUpdateMcpConfig,
    required this.onAddSkill,
    required this.onRemoveSkill,
  });

  final TextEditingController controller;
  final Future<List<AgentBlueprintToolCatalogItem>> toolCatalog;
  final Future<List<String>> skillCatalog;
  final ValueChanged<String> onAddTool;
  final ValueChanged<int> onRemoveTool;
  final AgentBlueprintToolChanged onUpdateTool;
  final AgentBlueprintToolConfigChanged onUpdateToolConfig;
  final AgentBlueprintAgentChanged onUpdateAgent;
  final AgentBlueprintModelChanged onUpdateModel;
  final AgentBlueprintRuntimeChanged onUpdateRuntime;
  final AgentBlueprintGuardrailsChanged onUpdateGuardrails;
  final Future<List<AgentBlueprintMcpServer>>? mcpServers;
  final AgentBlueprintMcpConfigChanged onUpdateMcpConfig;
  final ValueChanged<String> onAddSkill;
  final ValueChanged<int> onRemoveSkill;

  @override
  State<AgentBlueprintCanvas> createState() => _AgentBlueprintCanvasState();
}

class _AgentBlueprintCanvasState extends State<AgentBlueprintCanvas> {
  static const _canvasWidth = 920.0;
  static const _nodeSize = Size(190, 92);

  double get _canvasHeight {
    final tools = _nodes.where((node) => node.kind == AgentBlueprintNodeKind.tool).length;
    final skills = _nodes.where((node) => node.kind == AgentBlueprintNodeKind.skill).length;
    final runtimeTop = 390 + (tools > skills ? tools : skills) * 108.0;
    return runtimeTop + 260 > 620 ? runtimeTop + 260 : 620;
  }

  Size get _canvasSize => Size(_canvasWidth, _canvasHeight);
  late List<AgentBlueprintNode> _nodes;
  final Map<String, Offset> _positions = {};
  String? _selectedId;

  @override
  void initState() {
    super.initState();
    _nodes = _readNodes();
    _seedPositions();
    widget.controller.addListener(_onDocumentChanged);
  }

  @override
  void didUpdateWidget(covariant AgentBlueprintCanvas oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.controller != widget.controller) {
      oldWidget.controller.removeListener(_onDocumentChanged);
      widget.controller.addListener(_onDocumentChanged);
      _onDocumentChanged();
    }
  }

  @override
  void dispose() {
    widget.controller.removeListener(_onDocumentChanged);
    super.dispose();
  }

  List<AgentBlueprintNode> _readNodes() {
    try {
      final decoded = jsonDecode(widget.controller.text);
      if (decoded is! Map) return const [];
      return agentBlueprintNodes(Map<String, dynamic>.from(decoded));
    } on FormatException {
      return const [];
    }
  }

  void _onDocumentChanged() {
    final selectedBefore = _selected;
    final selectedIndex = selectedBefore?.sourceIndex;
    final selectedKind = selectedBefore?.kind;
    final next = _readNodes();
    final oldIds = _nodes.map((node) => node.id).join('|');
    final nextIds = next.map((node) => node.id).join('|');
    if (!mounted) return;
    setState(() {
      _nodes = next;
      if (oldIds != nextIds) {
        _positions.clear();
        _seedPositions();
      }
      if (selectedIndex != null && selectedKind != null) {
        final replacement = next.where((node) =>
            node.kind == selectedKind && node.sourceIndex == selectedIndex);
        _selectedId = replacement.isEmpty ? null : replacement.first.id;
      } else if (!_nodes.any((node) => node.id == _selectedId)) {
        _selectedId = null;
      }
    });
  }

  void _seedPositions() {
    var toolIndex = 0;
    var skillIndex = 0;
    final toolCount = _nodes.where((node) => node.kind == AgentBlueprintNodeKind.tool).length;
    final skillCount = _nodes.where((node) => node.kind == AgentBlueprintNodeKind.skill).length;
    final trustTop = 390 + (toolCount > skillCount ? toolCount : skillCount) * 108.0;

    for (final node in _nodes) {
      final position = switch (node.kind) {
        AgentBlueprintNodeKind.agent => const Offset(365, 32),
        AgentBlueprintNodeKind.model => const Offset(40, 180),
        AgentBlueprintNodeKind.tool => Offset(680, 170 + toolIndex++ * 108.0),
        AgentBlueprintNodeKind.skill => Offset(365, 360 + skillIndex++ * 108.0),
        AgentBlueprintNodeKind.guardrails => Offset(680, trustTop + 8),
        AgentBlueprintNodeKind.runtime => Offset(680, trustTop + 116),
      };
      _positions.putIfAbsent(node.id, () => position);
    }
  }

  AgentBlueprintNode? get _selected {
    for (final node in _nodes) {
      if (node.id == _selectedId) return node;
    }
    return null;
  }

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Row(
          children: [
            Icon(Icons.hub_outlined, color: Theme.of(context).colorScheme.primary),
            const SizedBox(width: 8),
            Expanded(
              child: Text('Agent Blueprint',
                  style: Theme.of(context).textTheme.titleMedium),
            ),
            TextButton.icon(
              onPressed: () => setState(() {
                _positions.clear();
                _seedPositions();
              }),
              icon: const Icon(Icons.center_focus_strong, size: 16),
              label: const Text('Reset layout'),
            ),
          ],
        ),
        const SizedBox(height: 4),
        Text(
          'Arrange configured capability blocks. Their placement is visual organization, not execution order or authorization.',
          style: Theme.of(context).textTheme.bodySmall,
        ),
        const SizedBox(height: 12),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Expanded(
                child: LayoutBuilder(builder: (context, constraints) {
                  final compact = constraints.maxWidth < 760;
                  final board = _buildBoard(context);
                  if (compact) {
                    return SingleChildScrollView(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          SingleChildScrollView(
                            scrollDirection: Axis.horizontal,
                            child: board,
                          ),
                          const SizedBox(height: 10),
                          AgentBlueprintInspector(
                            node: _selected,
                            onMove: _moveSelected,
                            onUpdateTool: widget.onUpdateTool,
                            onUpdateToolConfig: widget.onUpdateToolConfig,
                            onUpdateAgent: widget.onUpdateAgent,
                            onUpdateModel: widget.onUpdateModel,
                            onUpdateRuntime: widget.onUpdateRuntime,
                        onUpdateGuardrails: widget.onUpdateGuardrails,
                            onUpdateGuardrails: widget.onUpdateGuardrails,
                            mcpServers: widget.mcpServers,
                            onUpdateMcpConfig: widget.onUpdateMcpConfig,
                          ),
                        ],
                      ),
                    );
                  }
                  return Row(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Expanded(
                        child: SingleChildScrollView(
                          child: SingleChildScrollView(
                            scrollDirection: Axis.horizontal,
                            child: board,
                          ),
                        ),
                      ),
                      const SizedBox(width: 12),
                      AgentBlueprintInspector(
                        node: _selected,
                        onMove: _moveSelected,
                        onUpdateTool: widget.onUpdateTool,
                        onUpdateToolConfig: widget.onUpdateToolConfig,
                        onUpdateAgent: widget.onUpdateAgent,
                        onUpdateModel: widget.onUpdateModel,
                        onUpdateRuntime: widget.onUpdateRuntime,
                        mcpServers: widget.mcpServers,
                        onUpdateMcpConfig: widget.onUpdateMcpConfig,
                      ),
                    ],
                  );
                }),
              ),
              const SizedBox(height: 10),
              SizedBox(
                height: 220,
                child: SingleChildScrollView(
                  child: AgentBlueprintCapabilityCatalog(
                    toolCatalog: widget.toolCatalog,
                    skillCatalog: widget.skillCatalog,
                    configuredTools: _nodes.where((node) => node.kind == AgentBlueprintNodeKind.tool).toList(),
                    configuredSkills: _nodes.where((node) => node.kind == AgentBlueprintNodeKind.skill).toList(),
                    onAddTool: widget.onAddTool,
                    onRemoveTool: widget.onRemoveTool,
                    onAddSkill: widget.onAddSkill,
                    onRemoveSkill: widget.onRemoveSkill,
                  ),
                ),
              ),
            ],
          ),
        ),
      ],
    );
  }

  Widget _buildBoard(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Container(
      width: _canvasSize.width,
      height: _canvasSize.height,
      clipBehavior: Clip.hardEdge,
      decoration: BoxDecoration(
        color: colors.surfaceContainerLowest,
        border: Border.all(color: Theme.of(context).dividerColor),
        borderRadius: BorderRadius.circular(16),
      ),
      child: Stack(
        children: [
          const Positioned.fill(child: CustomPaint(painter: _BlueprintGridPainter())),
          for (final zone in AgentBlueprintZone.values)
            _zone(zone, context),
          for (final node in _nodes) _node(node, context),
          if (_nodes.isEmpty)
            const Positioned.fill(
              child: Center(child: Text('The current draft is not a valid agent JSON object. Switch to Pro to inspect and repair it.')),
            ),
          if (_nodes.length == 1)
            const Positioned(
              left: 24,
              right: 24,
              bottom: 18,
              child: Text(
                'Use the capability catalog below to add tools and published skills.',
                textAlign: TextAlign.center,
              ),
            ),
        ],
      ),
    );
  }

  Widget _zone(AgentBlueprintZone zone, BuildContext context) {
    final toolCount = _nodes.where((node) => node.kind == AgentBlueprintNodeKind.tool).length;
    final skillCount = _nodes.where((node) => node.kind == AgentBlueprintNodeKind.skill).length;
    final capabilityRows = toolCount > skillCount ? toolCount : skillCount;
    final trustTop = 390 + capabilityRows * 108.0;
    final rects = <AgentBlueprintZone, Rect>{
      AgentBlueprintZone.identity: const Rect.fromLTWH(330, 12, 260, 132),
      AgentBlueprintZone.reasoning: const Rect.fromLTWH(18, 150, 260, 150),
      AgentBlueprintZone.knowledge: const Rect.fromLTWH(18, 340, 260, 150),
      AgentBlueprintZone.actions: Rect.fromLTWH(642, 150, 260, toolCount == 0 ? 150 : toolCount * 108.0 + 24),
      AgentBlueprintZone.skills: Rect.fromLTWH(330, 340, 260, skillCount == 0 ? 150 : skillCount * 108.0 + 24),
      AgentBlueprintZone.trust: Rect.fromLTWH(642, trustTop, 260, 150),
    };
    final rect = rects[zone]!;
    final color = Theme.of(context).colorScheme;
    return Positioned(
      left: rect.left,
      top: rect.top,
      width: rect.width,
      height: rect.height,
      child: IgnorePointer(
        child: Container(
          padding: const EdgeInsets.all(10),
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(14),
            border: Border.all(color: color.outlineVariant.withValues(alpha: .55)),
            color: color.surface.withValues(alpha: .35),
          ),
          alignment: Alignment.topLeft,
          child: Text(zone.label, style: Theme.of(context).textTheme.labelSmall),
        ),
      ),
    );
  }

  void _moveSelected(Offset delta) {
    final id = _selectedId;
    if (id == null) return;
    final current = _positions[id] ?? const Offset(365, 32);
    setState(() {
      _positions[id] = Offset(
        (current.dx + delta.dx).clamp(0, _canvasSize.width - _nodeSize.width).toDouble(),
        (current.dy + delta.dy).clamp(0, _canvasSize.height - _nodeSize.height).toDouble(),
      );
    });
  }

  Widget _node(AgentBlueprintNode node, BuildContext context) {
    final position = _positions[node.id] ?? const Offset(365, 32);
    final selected = node.id == _selectedId;
    return Positioned(
      left: position.dx,
      top: position.dy,
      width: _nodeSize.width,
      height: _nodeSize.height,
      child: Semantics(
        button: true,
        selected: selected,
        label: '${node.title}. ${node.description}. Drag to rearrange.',
        child: GestureDetector(
        onPanUpdate: (details) {
          setState(() {
            final next = position + details.delta;
            _positions[node.id] = Offset(
              next.dx.clamp(0, _canvasSize.width - _nodeSize.width).toDouble(),
              next.dy.clamp(0, _canvasSize.height - _nodeSize.height).toDouble(),
            );
            _selectedId = node.id;
          });
        },
        child: InkWell(
          borderRadius: BorderRadius.circular(12),
          onTap: () => setState(() => _selectedId = node.id),
          child: Card(
          margin: EdgeInsets.zero,
          elevation: selected ? 4 : 1,
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(12),
            side: BorderSide(
              color: selected ? Theme.of(context).colorScheme.primary : Theme.of(context).dividerColor,
              width: selected ? 2 : 1,
            ),
          ),
          child: Padding(
            padding: const EdgeInsets.all(10),
            child: Row(
              children: [
                Icon(_iconFor(node.kind), size: 20),
                const SizedBox(width: 8),
                Expanded(
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(node.title, maxLines: 1, overflow: TextOverflow.ellipsis,
                          style: Theme.of(context).textTheme.labelLarge),
                      const SizedBox(height: 3),
                      Text(node.description, maxLines: 2, overflow: TextOverflow.ellipsis,
                          style: Theme.of(context).textTheme.bodySmall),
                    ],
                  ),
                ),
                const Icon(Icons.drag_indicator, size: 16),
              ],
            ),
          ),
          ),
        ),
      ),
      ),
    );
  }

  IconData _iconFor(AgentBlueprintNodeKind kind) => switch (kind) {
        AgentBlueprintNodeKind.agent => Icons.hub_outlined,
        AgentBlueprintNodeKind.model => Icons.psychology_outlined,
        AgentBlueprintNodeKind.tool => Icons.extension_outlined,
        AgentBlueprintNodeKind.skill => Icons.auto_awesome_outlined,
        AgentBlueprintNodeKind.runtime => Icons.tune_rounded,
        AgentBlueprintNodeKind.guardrails => Icons.shield_outlined,
      };
}

class _BlueprintGridPainter extends CustomPainter {
  const _BlueprintGridPainter();

  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint()
      ..color = const Color(0x18000000)
      ..strokeWidth = 1;
    const step = 24.0;
    for (var x = step; x < size.width; x += step) {
      for (var y = step; y < size.height; y += step) {
        canvas.drawCircle(Offset(x, y), 1, paint);
      }
    }
  }

  @override
  bool shouldRepaint(covariant CustomPainter oldDelegate) => false;
}
