import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'dart:math';

import '../../../app/utils/helper.dart';
import '../route/state/route_provider.dart';
import '../data/component_providers.dart';
import '../node/model/node_data.dart';
import '../node/model/port_data.dart';
import '../component/model/component_schema.dart';
import '../../../widgets/header/appbar_icons.dart';

final a2uiServiceProvider = Provider<A2UIService>((ref) => A2UIService(ref));

class A2UIService {
  final Ref ref;

  A2UIService(this.ref);

  Future<void> executeCommand(Map<String, dynamic> payload) async {
    try {
      final action = payload['action'] as String?;
      final data = payload['data'] as Map<String, dynamic>?;

      if (action == null || data == null) return;

      final routeId = ref.read(selectedRouteIdProvider);
      if (routeId == null) {
        print('A2UI Error: No active route selected.');
        return;
      }

      switch (action) {
        case 'ADD_NODE':
          await _handleAddNode(routeId, data);
          break;
        case 'CONNECT_NODES':
          _handleConnectNodes(routeId, data);
          break;
        case 'AUTO_LAYOUT':
          _handleAutoLayout(routeId);
          break;
        default:
          print('A2UI Warning: Unknown action $action');
      }
    } catch (e) {
      print('A2UI Error executing command: $e');
    }
  }

  Future<void> _handleAddNode(String routeId, Map<String, dynamic> data) async {
    final type = data['type'] as String?;
    if (type == null) return;

    // Fetch catalog
    final catalogAsyncValue = ref.read(componentCatalogProvider);
    final catalog = catalogAsyncValue.value;

    if (catalog == null) {
      print('A2UI Error: Catalog not loaded yet.');
      return;
    }

    final schema =
        catalog
            .where((s) => s.id == type || s.type.name == type || s.type == type)
            .firstOrNull ??
        catalog.where((s) => s.id.contains(type)).firstOrNull;

    if (schema == null) {
      print('A2UI Error: Component schema $type not found.');
      return;
    }

    // Determine position
    Offset position = const Offset(100, 100);
    if (data['position'] != null) {
      position = Offset(
        (data['position']['x'] as num?)?.toDouble() ?? 100,
        (data['position']['y'] as num?)?.toDouble() ?? 100,
      );
    } else {
      // Auto-place somewhere if no position is provided
      final route = ref.read(routesProvider).firstWhere((r) => r.id == routeId);
      final offset = route.nodes.length * 50.0;
      position = Offset(100 + offset, 100 + offset);
    }

    final nodeId = generateId('node_');
    final nodeGlobalKey = GlobalKey(debugLabel: 'node_$nodeId');

    final inputs =
        schema.input
            ?.map(
              (p) => PortData(
                label: p.label ?? 'input',
                nodeId: nodeId,
                key: GlobalKey(
                  debugLabel: '${nodeId}_input_${p.label ?? 'input'}',
                ),
                portType: PortType.input,
                portPosition: PortPosition.left,
              ),
            )
            .toList() ??
        [];

    final outputs =
        schema.output
            ?.map(
              (p) => PortData(
                label: p.label ?? 'output',
                nodeId: nodeId,
                key: GlobalKey(
                  debugLabel: '${nodeId}_output_${p.label ?? 'output'}',
                ),
                portType: PortType.output,
                portPosition: PortPosition.right,
              ),
            )
            .toList() ??
        [];

    final features =
        schema.features
            ?.map(
              (p) => PortData(
                label: p.label ?? 'feature',
                nodeId: nodeId,
                key: GlobalKey(
                  debugLabel: '${nodeId}_feature_${p.label ?? 'feature'}',
                ),
                portType: PortType.feature,
                portPosition: PortPosition.bottom,
              ),
            )
            .toList() ??
        [];

    final node = NodeData(
      id: nodeId,
      globalKey: nodeGlobalKey,
      type: schema.id,
      name: data['name'] ?? schema.name,
      properties: NodeProperties(
        icon: AppIcons.fromString(schema.icon),
        color: hexToColor(schema.color),
        fillColor: Colors.white,
        borderColor: Colors.grey,
        labelStyle: const TextStyle(
          fontFamily: 'Helvetica',
          fontSize: 11,
          fontWeight: FontWeight.normal,
          color: Color.fromARGB(255, 55, 55, 55),
        ),
      ),
      position: position,
      config: Map.from(schema.defaultConfig),
      ports: [...inputs, ...outputs, ...features],
    );

    ref.read(routesProvider.notifier).addNodeToRoute(routeId, node);
  }

  void _handleConnectNodes(String routeId, Map<String, dynamic> data) {
    final fromNodeId = data['fromNodeId'] as String?;
    final toNodeId = data['toNodeId'] as String?;

    if (fromNodeId == null || toNodeId == null) return;

    ref
        .read(routesProvider.notifier)
        .connectNodes(
          routeId,
          fromNodeId,
          toNodeId,
          sourcePortId: data['sourcePortId'],
          targetPortId: data['targetPortId'],
        );
  }

  void _handleAutoLayout(String routeId) {
    ref.read(routesProvider.notifier).autoLayout(routeId);
  }
}
