import 'dart:convert';

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

import 'package:wy_agent_core/agent/agent_catalog.dart';
import 'package:wy_agent_core/agent/agent_changed.dart';
import 'package:wy_agent_core/agent/agent_tool_catalog_item.dart';
import 'package:wy_agent_core/mcp/agent_mcp_inspector.dart';
import 'agent_capability_catalog.dart';
import 'agent_inspector.dart';
import 'agent_model_inspector.dart';
import 'agent_runtime_inspector.dart';
import 'agent_guardrails_inspector.dart';
import 'agent_tool_inspector.dart';
import 'agent_rag_search_inspector.dart';
import 'package:wy_agent_core/agent_model.dart';
import 'package:wy_agent_core/agent/agent_node_style.dart';

/// Spatial, non-semantic overview of the currently configured agent.
///
/// Dragging changes only local presentation positions. It never writes JSON,
/// creates credentials, grants permissions or implies execution order.
class AgentCanvas extends StatefulWidget {
  const AgentCanvas({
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
    this.loadSavedAgents,
    this.onDelegationChanged,
  });

  final TextEditingController controller;
  final Future<List<AgentToolCatalogItem>> toolCatalog;
  final Future<List<String>> skillCatalog;
  final ValueChanged<String> onAddTool;
  final ValueChanged<int> onRemoveTool;
  final AgentToolChanged onUpdateTool;
  final AgentToolConfigChanged onUpdateToolConfig;
  final AgentChanged onUpdateAgent;
  final AgentModelChanged onUpdateModel;
  final AgentRuntimeChanged onUpdateRuntime;
  final AgentGuardrailsChanged onUpdateGuardrails;
  final Future<List<AgentMcpServer>>? mcpServers;
  final AgentMcpConfigChanged onUpdateMcpConfig;
  final ValueChanged<String> onAddSkill;
  final ValueChanged<int> onRemoveSkill;
  final AgentSavedAgentLoader? loadSavedAgents;
  final AgentDelegationChanged? onDelegationChanged;

  @override
  State<AgentCanvas> createState() => _AgentCanvasState();
}

class _AgentCanvasState extends State<AgentCanvas> {
  static const _canvasWidth = 920.0;
  bool _compactNodes = false;

  Size get _nodeSize =>
      _compactNodes ? const Size(190, 76) : const Size(190, 92);

  static const _nodeGap = 16.0;

  double get _nodeStep => _nodeSize.height + _nodeGap;

  int get _capabilityRowCount {
    final tools = _nodes
        .where((node) => node.kind == AgentNodeKind.tool)
        .length;
    final skills = _nodes
        .where((node) => node.kind == AgentNodeKind.skill)
        .length;
    return tools > skills ? tools : skills;
  }

  double get _trustZoneTop => 390 + _capabilityRowCount * _nodeStep;

  double get _canvasHeight {
    final baseline = _trustZoneTop + 260 > 620.0 ? _trustZoneTop + 260 : 620.0;
    var positionedBottom = 0.0;
    for (final position in _positions.values) {
      final bottom = position.dy + _nodeSize.height + 32;
      if (bottom > positionedBottom) positionedBottom = bottom;
    }
    return positionedBottom > baseline ? positionedBottom : baseline;
  }

  Size get _canvasSize => Size(_canvasWidth, _canvasHeight);
  late List<AgentNode> _nodes;
  final Map<String, Offset> _positions = {};
  String? _selectedId;
  String? _focusedNodeId;
  final TransformationController _viewportController =
      TransformationController();
  final GlobalKey _canvasViewportKey = GlobalKey();
  double _zoom = 1;
  bool _hasInitializedViewport = false;
  final List<Map<String, Offset>> _undoLayouts = [];
  final List<Map<String, Offset>> _redoLayouts = [];
  static const int _maxLayoutHistory = 50;

  void _setZoom(double value) {
    final next = value.clamp(.35, 2.5).toDouble();
    _viewportController.value = Matrix4.identity()..scale(next);
  }

  void _onViewportChanged() {
    final next = _viewportController.value.getMaxScaleOnAxis();
    if (!mounted || (next - _zoom).abs() < .005) return;
    setState(() => _zoom = next);
  }

  @override
  void initState() {
    super.initState();
    _nodes = _readNodes();
    _seedPositions();
    widget.controller.addListener(_onDocumentChanged);
    _viewportController.addListener(_onViewportChanged);
  }

  @override
  void didUpdateWidget(covariant AgentCanvas oldWidget) {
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
    _viewportController.removeListener(_onViewportChanged);
    _viewportController.dispose();
    super.dispose();
  }

  List<AgentNode> _readNodes() {
    try {
      final decoded = jsonDecode(widget.controller.text);
      if (decoded is! Map) return const [];
      return AgentNodes(Map<String, dynamic>.from(decoded));
    } on FormatException {
      return const [];
    }
  }

  String _layoutFingerprint(AgentNode node) => switch (node.kind) {
    AgentNodeKind.tool => 'tool:${node.title}',
    AgentNodeKind.skill => 'skill:${node.title}',
    _ => node.kind.name,
  };

  void _onDocumentChanged() {
    final selectedBefore = _selected;
    final previousNodes = _nodes;
    final previousPositions = Map<String, Offset>.from(_positions);
    final next = _readNodes();
    final oldIds = previousNodes.map((node) => node.id).join('|');
    final nextIds = next.map((node) => node.id).join('|');
    if (!mounted) return;

    setState(() {
      _nodes = next;
      if (oldIds != nextIds) {
        final retained = <String, Offset>{};
        final consumedOldIds = <String>{};

        // Preserve exact identities first, then remap index-based tool/skill
        // identities when an earlier item was removed from the source list.
        for (final node in next) {
          final position = previousPositions[node.id];
          if (position != null) {
            retained[node.id] = position;
            consumedOldIds.add(node.id);
          }
        }

        final oldByFingerprint = <String, List<AgentNode>>{};
        for (final oldNode in previousNodes) {
          if (consumedOldIds.contains(oldNode.id) ||
              !previousPositions.containsKey(oldNode.id)) {
            continue;
          }
          oldByFingerprint
              .putIfAbsent(_layoutFingerprint(oldNode), () => [])
              .add(oldNode);
        }

        for (final node in next) {
          if (retained.containsKey(node.id)) continue;
          final candidates = oldByFingerprint[_layoutFingerprint(node)];
          if (candidates == null || candidates.isEmpty) continue;
          final previous = candidates.removeAt(0);
          retained[node.id] = previousPositions[previous.id]!;
        }

        _positions
          ..clear()
          ..addAll(retained);
        _undoLayouts.clear();
        _redoLayouts.clear();
      }

      _seedPositions();
      if (selectedBefore != null) {
        final replacement = next.where(
          (node) =>
              _layoutFingerprint(node) == _layoutFingerprint(selectedBefore),
        );
        _selectedId = replacement.isEmpty ? null : replacement.first.id;
      } else if (!_nodes.any((node) => node.id == _selectedId)) {
        _selectedId = null;
      }
    });
  }

  void _seedPositions() {
    var toolIndex = 0;
    var skillIndex = 0;
    final trustTop = _trustZoneTop;

    for (final node in _nodes) {
      final preferred = switch (node.kind) {
        AgentNodeKind.agent => const Offset(365, 32),
        AgentNodeKind.model => const Offset(40, 180),
        AgentNodeKind.tool => Offset(680, 170 + toolIndex++ * _nodeStep),
        AgentNodeKind.skill => Offset(365, 360 + skillIndex++ * _nodeStep),
        AgentNodeKind.guardrails => Offset(680, trustTop + 8),
        AgentNodeKind.runtime => Offset(680, trustTop + 116),
      };
      _positions.putIfAbsent(node.id, () => _findAvailablePosition(preferred));
    }
  }

  Offset _findAvailablePosition(Offset preferred) {
    var candidate = preferred;
    final step = _nodeStep;
    while (_overlapsExistingNode(candidate)) {
      candidate = Offset(preferred.dx, candidate.dy + step);
    }
    return candidate;
  }

  bool _overlapsExistingNode(Offset candidate) {
    final proposed = Rect.fromLTWH(
      candidate.dx,
      candidate.dy,
      _nodeSize.width,
      _nodeSize.height,
    ).inflate(8);
    for (final position in _positions.values) {
      final occupied = Rect.fromLTWH(
        position.dx,
        position.dy,
        _nodeSize.width,
        _nodeSize.height,
      ).inflate(8);
      if (proposed.overlaps(occupied)) return true;
    }
    return false;
  }

  AgentNode? get _selected {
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
        _buildWorkspaceHeader(context),
        const SizedBox(height: 10),
        Expanded(
          child: LayoutBuilder(
            builder: (context, constraints) {
              if (constraints.maxWidth >= 1120) {
                return Row(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    SizedBox(width: 264, child: _buildCatalogPanel()),
                    const SizedBox(width: 12),
                    Expanded(child: _buildCanvasWorkspace(context)),
                    const SizedBox(width: 12),
                    SizedBox(width: 296, child: _buildInspectorPanel()),
                  ],
                );
              }
              if (constraints.maxWidth >= 760) {
                return Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Expanded(
                      child: Row(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          Expanded(child: _buildCanvasWorkspace(context)),
                          const SizedBox(width: 12),
                          SizedBox(width: 272, child: _buildInspectorPanel()),
                        ],
                      ),
                    ),
                    const SizedBox(height: 10),
                    SizedBox(height: 208, child: _buildCatalogPanel()),
                  ],
                );
              }
              return DefaultTabController(
                length: 3,
                child: Column(
                  children: [
                    const TabBar(
                      tabs: [
                        Tab(
                          icon: Icon(Icons.dashboard_outlined),
                          text: 'Canvas',
                        ),
                        Tab(icon: Icon(Icons.tune_outlined), text: 'Configure'),
                        Tab(
                          icon: Icon(Icons.widgets_outlined),
                          text: 'Catalog',
                        ),
                      ],
                    ),
                    Expanded(
                      child: TabBarView(
                        children: [
                          _buildCanvasWorkspace(context),
                          _buildInspectorPanel(),
                          _buildCatalogPanel(),
                        ],
                      ),
                    ),
                  ],
                ),
              );
            },
          ),
        ),
      ],
    );
  }

  String _workspaceStatusSummary() {
    final needsSetup = _nodes
        .where((node) => node.status == AgentNodeStatus.needsConfiguration)
        .length;
    if (needsSetup == 0) {
      return 'Required identifiers are present · server validation remains authoritative.';
    }
    return '$needsSetup block${needsSetup == 1 ? '' : 's'} ${needsSetup == 1 ? 'needs' : 'need'} setup · authoring hint only.';
  }

  Widget _buildWorkspaceHeader(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Row(
      children: [
        Icon(Icons.hub_outlined, color: colors.primary),
        const SizedBox(width: 8),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                'Agent Blueprint',
                style: Theme.of(context).textTheme.titleMedium,
              ),
              Text(
                _workspaceStatusSummary(),
                style: Theme.of(context).textTheme.bodySmall,
              ),
            ],
          ),
        ),
        IconButton(
          tooltip: 'Find block',
          onPressed: _showNodeNavigator,
          icon: const Icon(Icons.search),
        ),
        IconButton(
          tooltip: 'Zoom out',
          onPressed: () => _setZoom(_zoom - .1),
          icon: const Icon(Icons.remove),
        ),
        Text(
          '${(_zoom * 100).round()}%',
          style: Theme.of(context).textTheme.labelMedium,
        ),
        IconButton(
          tooltip: 'Zoom in',
          onPressed: () => _setZoom(_zoom + .1),
          icon: const Icon(Icons.add),
        ),
        IconButton(
          tooltip: 'Reset zoom and pan',
          onPressed: () => _setZoom(1),
          icon: const Icon(Icons.center_focus_strong),
        ),
        PopupMenuButton<String>(
          tooltip: 'Canvas options',
          onSelected: (value) {
            if (value == 'overview') {
              _fitOverview();
            } else if (value.startsWith('zone:')) {
              final zoneName = value.substring('zone:'.length);
              for (final zone in AgentZone.values) {
                if (zone.name == zoneName) {
                  _focusZone(zone);
                  break;
                }
              }
            } else if (value == 'density:compact') {
              setState(() => _compactNodes = true);
            } else if (value == 'density:comfortable') {
              setState(() => _compactNodes = false);
            } else if (value == 'reset-layout') {
              _recordLayoutUndo();
              setState(() {
                _positions.clear();
                _seedPositions();
              });
            } else if (value == 'reset-view') {
              _setZoom(1);
            }
          },
          itemBuilder: (context) => [
            PopupMenuItem(
              enabled: _undoLayouts.isNotEmpty,
              onTap: _undoLayout,
              child: const ListTile(
                dense: true,
                leading: Icon(Icons.undo),
                title: Text('Undo layout change'),
                trailing: Text('Ctrl/⌘ Z'),
              ),
            ),
            PopupMenuItem(
              enabled: _redoLayouts.isNotEmpty,
              onTap: _redoLayout,
              child: const ListTile(
                dense: true,
                leading: Icon(Icons.redo),
                title: Text('Redo layout change'),
                trailing: Text('Ctrl/⌘ ⇧ Z'),
              ),
            ),
            const PopupMenuDivider(),
            const PopupMenuItem(
              value: 'overview',
              child: ListTile(
                dense: true,
                leading: Icon(Icons.fit_screen),
                title: Text('Fit entire blueprint'),
              ),
            ),
            for (final zone in AgentZone.values)
              if (_zoneCount(zone) > 0)
                PopupMenuItem(
                  value: 'zone:${zone.name}',
                  child: ListTile(
                    dense: true,
                    leading: Icon(_zoneIcon(zone)),
                    title: Text(zone.label),
                    trailing: Text('${_zoneCount(zone)}'),
                  ),
                ),
            const PopupMenuDivider(),
            PopupMenuItem(
              value: _compactNodes ? 'density:comfortable' : 'density:compact',
              child: ListTile(
                dense: true,
                leading: Icon(
                  _compactNodes
                      ? Icons.view_agenda_outlined
                      : Icons.view_compact_alt_outlined,
                ),
                title: Text(
                  _compactNodes
                      ? 'Use comfortable blocks'
                      : 'Use compact blocks',
                ),
              ),
            ),
            const PopupMenuDivider(),
            PopupMenuItem(
              value: 'reset-layout',
              child: ListTile(
                dense: true,
                leading: Icon(Icons.restart_alt),
                title: Text('Reset block positions'),
              ),
            ),
            PopupMenuItem(
              value: 'reset-view',
              child: ListTile(
                dense: true,
                leading: Icon(Icons.center_focus_strong),
                title: Text('Reset zoom and pan'),
              ),
            ),
          ],
          child: const Padding(
            padding: EdgeInsets.all(8),
            child: Icon(Icons.more_vert),
          ),
        ),
      ],
    );
  }

  Widget _buildCanvasWorkspace(BuildContext context) {
    return Focus(
      canRequestFocus: false,
      onKeyEvent: _handleCanvasShortcut,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Expanded(
            child: LayoutBuilder(
              builder: (context, constraints) {
                if (!_hasInitializedViewport) {
                  _hasInitializedViewport = true;
                  WidgetsBinding.instance.addPostFrameCallback((_) {
                    if (!mounted) return;
                    final widthScale = constraints.maxWidth / _canvasSize.width;
                    final heightScale =
                        constraints.maxHeight / _canvasSize.height;
                    _setZoom(
                      (widthScale < heightScale ? widthScale : heightScale)
                          .clamp(.35, 1.0),
                    );
                  });
                }
                return Container(
                  key: _canvasViewportKey,
                  clipBehavior: Clip.hardEdge,
                  decoration: BoxDecoration(
                    border: Border.all(color: Theme.of(context).dividerColor),
                    borderRadius: BorderRadius.circular(16),
                  ),
                  child: InteractiveViewer(
                    transformationController: _viewportController,
                    constrained: false,
                    boundaryMargin: const EdgeInsets.all(320),
                    minScale: .35,
                    maxScale: 2.5,
                    panEnabled: true,
                    scaleEnabled: true,
                    child: _buildBoard(context),
                  ),
                );
              },
            ),
          ),
          const SizedBox(height: 6),
          Text(
            'Drag to arrange · Tab to focus · Arrow keys move · Shift+Arrow moves farther · Ctrl/⌘ Z undo, Shift+Z redo. Layout does not define execution order.',
            style: Theme.of(context).textTheme.bodySmall,
            maxLines: 2,
          ),
        ],
      ),
    );
  }

  Widget _buildCatalogPanel() {
    return SingleChildScrollView(
      child: AgentCapabilityCatalog(
        toolCatalog: widget.toolCatalog,
        skillCatalog: widget.skillCatalog,
        configuredTools: _nodes
            .where((node) => node.kind == AgentNodeKind.tool)
            .toList(),
        configuredSkills: _nodes
            .where((node) => node.kind == AgentNodeKind.skill)
            .toList(),
        onAddTool: widget.onAddTool,
        onRemoveTool: widget.onRemoveTool,
        onAddSkill: widget.onAddSkill,
        onRemoveSkill: widget.onRemoveSkill,
      ),
    );
  }

  Widget _buildInspectorPanel() {
    return SingleChildScrollView(
      child: AgentInspector(
        node: _selected,
        onMove: _moveSelected,
        onUpdateTool: widget.onUpdateTool,
        onUpdateToolConfig: widget.onUpdateToolConfig,
        onUpdateAgent: widget.onUpdateAgent,
        onUpdateModel: widget.onUpdateModel,
        onUpdateRuntime: widget.onUpdateRuntime,
        onUpdateGuardrails: widget.onUpdateGuardrails,
        mcpServers: widget.mcpServers,
        onUpdateMcpConfig: widget.onUpdateMcpConfig,
        loadSavedAgents: widget.loadSavedAgents,
        onDelegationChanged: widget.onDelegationChanged,
      ),
    );
  }

  Widget _buildBoard(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return DragTarget<AgentCatalogDragData>(
      key: const ValueKey('agent-blueprint-canvas-drop-target'),
      onWillAcceptWithDetails: (_) => true,
      onAcceptWithDetails: (details) => _addCatalogCapability(details.data),
      builder: (context, candidates, rejected) {
        final accepting = candidates.isNotEmpty;
        return AnimatedContainer(
          duration: const Duration(milliseconds: 120),
          width: _canvasSize.width,
          height: _canvasSize.height,
          decoration: BoxDecoration(
            color: colors.surfaceContainerLowest,
            border: Border.all(
              color: accepting
                  ? colors.primary
                  : Theme.of(context).dividerColor,
              width: accepting ? 2 : 1,
            ),
            borderRadius: BorderRadius.circular(16),
          ),
          child: ClipRRect(
            borderRadius: BorderRadius.circular(16),
            child: Stack(
              children: [
                Positioned.fill(
                  child: CustomPaint(
                    painter: _BlueprintGridPainter(
                      color: colors.outlineVariant.withValues(alpha: .28),
                    ),
                  ),
                ),
                for (final zone in AgentZone.values) _zone(zone, context),
                for (final node in _nodes) _node(node, context),
                if (_nodes.isEmpty)
                  const Positioned.fill(
                    child: Center(
                      child: Text(
                        'The current draft is not a valid agent JSON object. Switch to Pro to inspect and repair it.',
                      ),
                    ),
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
                if (accepting)
                  Positioned(
                    top: 16,
                    right: 16,
                    child: IgnorePointer(
                      child: Chip(
                        avatar: const Icon(Icons.add_circle_outline, size: 18),
                        label: const Text('Release to add capability'),
                        backgroundColor: colors.primaryContainer,
                      ),
                    ),
                  ),
              ],
            ),
          ),
        );
      },
    );
  }

  void _addCatalogCapability(AgentCatalogDragData data) {
    switch (data.kind) {
      case AgentCatalogItemKind.tool:
        widget.onAddTool(data.identifier);
        break;
      case AgentCatalogItemKind.skill:
        widget.onAddSkill(data.identifier);
        break;
    }
  }

  int _zoneCount(AgentZone zone) =>
      _nodes.where((node) => node.zone == zone).length;

  IconData _zoneIcon(AgentZone zone) => switch (zone) {
    AgentZone.identity => Icons.badge_outlined,
    AgentZone.reasoning => Icons.psychology_outlined,
    AgentZone.knowledge => Icons.menu_book_outlined,
    AgentZone.actions => Icons.bolt_outlined,
    AgentZone.skills => Icons.extension_outlined,
    AgentZone.trust => Icons.shield_outlined,
  };

  Rect _zoneBounds(AgentZone zone) {
    final toolCount = _nodes
        .where((node) => node.kind == AgentNodeKind.tool)
        .length;
    final skillCount = _nodes
        .where((node) => node.kind == AgentNodeKind.skill)
        .length;
    final actionsHeight = toolCount == 0
        ? 150.0
        : (toolCount - 1) * _nodeStep + _nodeSize.height + 40;
    final skillsHeight = skillCount == 0
        ? 150.0
        : (skillCount - 1) * _nodeStep + _nodeSize.height + 40;
    final fallback = switch (zone) {
      AgentZone.identity => const Rect.fromLTWH(330, 12, 260, 132),
      AgentZone.reasoning => const Rect.fromLTWH(18, 150, 260, 150),
      AgentZone.knowledge => const Rect.fromLTWH(18, 340, 260, 150),
      AgentZone.actions => Rect.fromLTWH(642, 150, 260, actionsHeight),
      AgentZone.skills => Rect.fromLTWH(330, 340, 260, skillsHeight),
      AgentZone.trust => Rect.fromLTWH(642, _trustZoneTop, 260, 260),
    };
    return _includePositionedNodes(zone, fallback);
  }

  Rect _includePositionedNodes(AgentZone zone, Rect fallback) {
    var top = fallback.top;
    var bottom = fallback.bottom;
    for (final node in _nodes.where((node) => node.zone == zone)) {
      final position = _positions[node.id];
      if (position == null) continue;
      final nodeTop = position.dy - 20;
      final nodeBottom = position.dy + _nodeSize.height + 20;
      if (nodeTop < top) top = nodeTop;
      if (nodeBottom > bottom) bottom = nodeBottom;
    }
    return Rect.fromLTRB(fallback.left, top, fallback.right, bottom);
  }

  void _focusZone(AgentZone zone) {
    _focusCanvasRect(_zoneBounds(zone));
  }

  void _fitOverview() {
    final viewport = _canvasViewportKey.currentContext?.findRenderObject();
    if (viewport is! RenderBox || !viewport.hasSize) return;
    final scale = (viewport.size.width / _canvasSize.width)
        .clamp(.35, 1.0)
        .toDouble();
    final heightScale = (viewport.size.height / _canvasSize.height)
        .clamp(.35, 1.0)
        .toDouble();
    final fitScale = scale < heightScale ? scale : heightScale;
    final offset = Offset(
      (viewport.size.width - _canvasSize.width * fitScale) / 2,
      (viewport.size.height - _canvasSize.height * fitScale) / 2,
    );
    _viewportController.value = Matrix4.identity()
      ..translate(offset.dx, offset.dy)
      ..scale(fitScale);
  }

  void _focusCanvasRect(Rect rect) {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      final viewport = _canvasViewportKey.currentContext?.findRenderObject();
      if (viewport is! RenderBox || !viewport.hasSize) return;
      final widthScale = viewport.size.width / rect.width;
      final heightScale = viewport.size.height / rect.height;
      final targetScale = (widthScale < heightScale ? widthScale : heightScale)
          .clamp(.35, 1.8)
          .toDouble();
      final scale = targetScale;
      final center = rect.center;
      final translation = Offset(
        viewport.size.width / 2 - center.dx * scale,
        viewport.size.height / 2 - center.dy * scale,
      );
      _viewportController.value = Matrix4.identity()
        ..translate(translation.dx, translation.dy)
        ..scale(scale);
    });
  }

  Widget _zone(AgentZone zone, BuildContext context) {
    final rect = _zoneBounds(zone);
    final count = _zoneCount(zone);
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
            border: Border.all(
              color: color.outlineVariant.withValues(alpha: .55),
            ),
            color: color.surface.withValues(alpha: .35),
          ),
          alignment: Alignment.topLeft,
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              Text(zone.label, style: Theme.of(context).textTheme.labelSmall),
              const SizedBox(width: 6),
              DecoratedBox(
                decoration: BoxDecoration(
                  color: color.surfaceContainerHighest,
                  borderRadius: BorderRadius.circular(10),
                ),
                child: Padding(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 6,
                    vertical: 2,
                  ),
                  child: Text(
                    '$count',
                    style: Theme.of(context).textTheme.labelSmall,
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Future<void> _showNodeNavigator() async {
    if (_nodes.isEmpty) return;
    final queryController = TextEditingController();
    final selectedNode = await showDialog<AgentNode>(
      context: context,
      builder: (dialogContext) => StatefulBuilder(
        builder: (context, setDialogState) {
          final query = queryController.text.trim().toLowerCase();
          final matches = _nodes
              .where((node) {
                if (query.isEmpty) return true;
                return node.title.toLowerCase().contains(query) ||
                    node.description.toLowerCase().contains(query) ||
                    node.kind.name.toLowerCase().contains(query) ||
                    node.statusLabel.toLowerCase().contains(query);
              })
              .toList(growable: false);
          return AlertDialog(
            title: const Text('Find a block'),
            content: SizedBox(
              width: 440,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  TextField(
                    controller: queryController,
                    autofocus: true,
                    decoration: const InputDecoration(
                      prefixIcon: Icon(Icons.search),
                      hintText: 'Search name, description, type or status',
                      border: OutlineInputBorder(),
                    ),
                    onChanged: (_) => setDialogState(() {}),
                  ),
                  const SizedBox(height: 12),
                  SizedBox(
                    height: 320,
                    child: matches.isEmpty
                        ? const Center(child: Text('No matching blocks'))
                        : ListView.separated(
                            itemCount: matches.length,
                            separatorBuilder: (_, __) =>
                                const Divider(height: 1),
                            itemBuilder: (context, index) {
                              final node = matches[index];
                              return ListTile(
                                leading: Icon(AgentNodeStyle.iconFor(node.kind)),
                                title: Text(node.title),
                                subtitle: Text(
                                  '${node.kind.name} · ${node.statusLabel}',
                                ),
                                onTap: () =>
                                    Navigator.of(dialogContext).pop(node),
                              );
                            },
                          ),
                  ),
                ],
              ),
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.of(dialogContext).pop(),
                child: const Text('Close'),
              ),
            ],
          );
        },
      ),
    );
    queryController.dispose();
    if (!mounted || selectedNode == null) return;
    _selectAndCenterNode(selectedNode.id);
  }

  void _selectAndCenterNode(String id) {
    AgentNode? node;
    for (final candidate in _nodes) {
      if (candidate.id == id) {
        node = candidate;
        break;
      }
    }
    if (node == null) return;
    setState(() => _selectedId = id);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      final renderObject = _canvasViewportKey.currentContext
          ?.findRenderObject();
      if (renderObject is! RenderBox || !renderObject.hasSize) return;
      final scale = _viewportController.value.getMaxScaleOnAxis();
      final position = _positions[id] ?? const Offset(365, 32);
      final center =
          position + Offset(_nodeSize.width / 2, _nodeSize.height / 2);
      final translation = Offset(
        renderObject.size.width / 2 - center.dx * scale,
        renderObject.size.height / 2 - center.dy * scale,
      );
      _viewportController.value = Matrix4.identity()
        ..translate(translation.dx, translation.dy)
        ..scale(scale);
    });
  }

  void _recordLayoutUndo() {
    _undoLayouts.add(Map<String, Offset>.from(_positions));
    if (_undoLayouts.length > _maxLayoutHistory) {
      _undoLayouts.removeAt(0);
    }
    _redoLayouts.clear();
  }

  void _restoreLayout(Map<String, Offset> layout) {
    setState(() {
      _positions
        ..clear()
        ..addAll(layout);
    });
  }

  void _undoLayout() {
    if (_undoLayouts.isEmpty) return;
    _redoLayouts.add(Map<String, Offset>.from(_positions));
    _restoreLayout(_undoLayouts.removeLast());
  }

  void _redoLayout() {
    if (_redoLayouts.isEmpty) return;
    _undoLayouts.add(Map<String, Offset>.from(_positions));
    _restoreLayout(_redoLayouts.removeLast());
  }

  void _moveNode(String id, Offset delta) {
    final current = _positions[id] ?? const Offset(365, 32);
    final next = Offset(
      (current.dx + delta.dx)
          .clamp(0, _canvasSize.width - _nodeSize.width)
          .toDouble(),
      (current.dy + delta.dy)
          .clamp(0, _canvasSize.height - _nodeSize.height)
          .toDouble(),
    );
    if (next == current) return;
    _recordLayoutUndo();
    setState(() {
      _positions[id] = next;
      _selectedId = id;
    });
  }

  void _moveSelected(Offset delta) {
    final id = _selectedId;
    if (id == null) return;
    _moveNode(id, delta);
  }

  KeyEventResult _handleNodeKeyEvent(
    AgentNode node,
    FocusNode focusNode,
    KeyEvent event,
  ) {
    if (event is! KeyDownEvent) return KeyEventResult.ignored;
    final distance = HardwareKeyboard.instance.isShiftPressed ? 24.0 : 8.0;
    final delta = switch (event.logicalKey) {
      LogicalKeyboardKey.arrowLeft => Offset(-distance, 0),
      LogicalKeyboardKey.arrowRight => Offset(distance, 0),
      LogicalKeyboardKey.arrowUp => Offset(0, -distance),
      LogicalKeyboardKey.arrowDown => Offset(0, distance),
      _ => null,
    };
    if (delta != null) {
      _moveNode(node.id, delta);
      return KeyEventResult.handled;
    }
    if (event.logicalKey == LogicalKeyboardKey.enter ||
        event.logicalKey == LogicalKeyboardKey.space) {
      setState(() => _selectedId = node.id);
      focusNode.requestFocus();
      return KeyEventResult.handled;
    }
    return KeyEventResult.ignored;
  }

  KeyEventResult _handleCanvasShortcut(FocusNode _, KeyEvent event) {
    if (event is! KeyDownEvent) return KeyEventResult.ignored;
    final keyboard = HardwareKeyboard.instance;
    final commandPressed = keyboard.isControlPressed || keyboard.isMetaPressed;
    if (!commandPressed) return KeyEventResult.ignored;
    if (event.logicalKey == LogicalKeyboardKey.keyZ) {
      if (keyboard.isShiftPressed) {
        _redoLayout();
      } else {
        _undoLayout();
      }
      return KeyEventResult.handled;
    }
    if (event.logicalKey == LogicalKeyboardKey.keyY) {
      _redoLayout();
      return KeyEventResult.handled;
    }
    return KeyEventResult.ignored;
  }

  Widget _node(AgentNode node, BuildContext context) {
    final position = _positions[node.id] ?? const Offset(365, 32);
    final selected = node.id == _selectedId;
    final focused = node.id == _focusedNodeId;
    final colors = Theme.of(context).colorScheme;
    final accent = AgentNodeStyle.accentFor(node.kind, colors);
    final family = node.isDelegation
        ? 'Delegation'
        : AgentNodeStyle.familyLabel(node.kind);
    final statusColor = AgentNodeStyle.statusColor(node.status, colors);
    return Positioned(
      left: position.dx,
      top: position.dy,
      width: _nodeSize.width,
      height: _nodeSize.height,
      child: Semantics(
        button: true,
        focusable: true,
        selected: selected,
        label:
            '$family capability. ${node.title}. ${node.description}. ${node.statusLabel}. Use arrow keys to move; hold Shift to move farther. Layout only.',
        child: Focus(
          skipTraversal: false,
          onFocusChange: (hasFocus) {
            if (!mounted) return;
            setState(() {
              _focusedNodeId = hasFocus
                  ? node.id
                  : (_focusedNodeId == node.id ? null : _focusedNodeId);
              if (hasFocus) _selectedId = node.id;
            });
          },
          onKeyEvent: (focusNode, event) =>
              _handleNodeKeyEvent(node, focusNode, event),
          child: Builder(
            builder: (nodeContext) => GestureDetector(
              onPanStart: (_) => _recordLayoutUndo(),
              onPanUpdate: (details) {
                setState(() {
                  final next = position + details.delta;
                  _positions[node.id] = Offset(
                    next.dx
                        .clamp(0, _canvasSize.width - _nodeSize.width)
                        .toDouble(),
                    next.dy
                        .clamp(0, _canvasSize.height - _nodeSize.height)
                        .toDouble(),
                  );
                  _selectedId = node.id;
                });
              },
              child: InkWell(
                borderRadius: BorderRadius.circular(12),
                onTap: () {
                  Focus.of(nodeContext).requestFocus();
                  setState(() => _selectedId = node.id);
                },
                child: Card(
                  margin: EdgeInsets.zero,
                  elevation: selected ? 4 : 1,
                  shape: RoundedRectangleBorder(
                    borderRadius: BorderRadius.circular(
                      AgentNodeStyle.cornerRadius(node.kind),
                    ),
                    side: BorderSide(
                      color: focused
                          ? colors.primary
                          : selected
                          ? colors.primary
                          : colors.outlineVariant,
                      width: focused
                          ? 3
                          : selected
                          ? 2
                          : 1,
                    ),
                  ),
                  child: Padding(
                    padding: EdgeInsets.all(_compactNodes ? 6 : 8),
                    child: Row(
                      children: [
                        Tooltip(
                          message: '$family capability',
                          child: Container(
                            width: 30,
                            height: 30,
                            decoration: BoxDecoration(
                              color: accent.withValues(alpha: .12),
                              borderRadius: BorderRadius.circular(9),
                            ),
                            child: ClipRRect(
                              borderRadius: BorderRadius.circular(9),
                              child: Row(
                                children: [
                                  Container(width: 3, color: accent),
                                  Expanded(
                                    child: Center(
                                      child: Icon(
                                        node.isDelegation
                                            ? Icons.account_tree_outlined
                                            : AgentNodeStyle.iconFor(node.kind),
                                        size: 18,
                                        color: accent,
                                      ),
                                    ),
                                  ),
                                ],
                              ),
                            ),
                          ),
                        ),
                        const SizedBox(width: 7),
                        Expanded(
                          child: Column(
                            mainAxisAlignment: MainAxisAlignment.center,
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(
                                node.title,
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: Theme.of(context).textTheme.labelLarge,
                              ),
                              const SizedBox(height: 3),
                              Text(
                                node.description,
                                maxLines: _compactNodes ? 1 : 2,
                                overflow: TextOverflow.ellipsis,
                                style: Theme.of(context).textTheme.bodySmall,
                              ),
                              const SizedBox(height: 2),
                              Row(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  Icon(
                                    AgentNodeStyle.statusIcon(node.status),
                                    size: 12,
                                    color: statusColor,
                                  ),
                                  const SizedBox(width: 4),
                                  Flexible(
                                    child: Text(
                                      node.statusLabel,
                                      maxLines: 1,
                                      overflow: TextOverflow.ellipsis,
                                      style: Theme.of(context)
                                          .textTheme
                                          .labelSmall
                                          ?.copyWith(
                                            color: statusColor,
                                            fontWeight: FontWeight.w600,
                                          ),
                                    ),
                                  ),
                                ],
                              ),
                            ],
                          ),
                        ),
                        PopupMenuButton<String>(
                          tooltip: 'Block actions',
                          iconSize: 18,
                          padding: EdgeInsets.zero,
                          onSelected: (action) {
                            if (action == 'center' || action == 'configure') {
                              _selectAndCenterNode(node.id);
                            }
                          },
                          itemBuilder: (context) => const [
                            PopupMenuItem(
                              value: 'center',
                              child: ListTile(
                                dense: true,
                                leading: Icon(Icons.center_focus_strong),
                                title: Text('Center in canvas'),
                              ),
                            ),
                            PopupMenuItem(
                              value: 'configure',
                              child: ListTile(
                                dense: true,
                                leading: Icon(Icons.tune),
                                title: Text('Open configuration'),
                              ),
                            ),
                          ],
                        ),
                        const Icon(Icons.drag_indicator, size: 16),
                      ],
                    ),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _BlueprintGridPainter extends CustomPainter {
  const _BlueprintGridPainter({required this.color});

  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint()
      ..color = color
      ..strokeWidth = 1;
    const step = 24.0;
    for (var x = step; x < size.width; x += step) {
      for (var y = step; y < size.height; y += step) {
        canvas.drawCircle(Offset(x, y), 1, paint);
      }
    }
  }

  @override
  bool shouldRepaint(covariant _BlueprintGridPainter oldDelegate) =>
      color != oldDelegate.color;
}
