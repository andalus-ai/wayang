import 'dart:math' as math;
import 'dart:ui';

import 'package:material_ui/material_ui.dart';

import 'bpmn.dart';
import 'node_geometry.dart';
import 'selection.dart';

/// Maps between canvas coordinates and a minimap of a given pixel [size]. The world shown is every node plus the visible [viewport],
/// padded, so the viewport rectangle is never off the map.
class MinimapGeometry {
  MinimapGeometry._(this.world, this.scale, this.offset, this.size);

  final Rect world;
  final double scale;
  final Offset
  offset; // centres the world inside the minimap when its aspect differs
  final Size size;

  factory MinimapGeometry.of(BpmnDiagram diagram, Rect viewport, Size size) {
    var world = viewport;
    for (final n in diagram.nodeList) {
      final s = bpmnNodeSize(n.type);
      world = world.expandToInclude(Rect.fromLTWH(n.x, n.y, s.width, s.height));
    }
    for (final n in diagram.noteList) {
      world = world.expandToInclude(
        Rect.fromLTWH(n.x, n.y, BpmnNote.width, BpmnNote.height),
      );
    }
    world = world.inflate(40);
    final scale = math.min(
      size.width / world.width,
      size.height / world.height,
    );
    final offset = Offset(
      (size.width - world.width * scale) / 2,
      (size.height - world.height * scale) / 2,
    );
    return MinimapGeometry._(world, scale, offset, size);
  }

  Rect toMap(Rect r) => Rect.fromLTWH(
    offset.dx + (r.left - world.left) * scale,
    offset.dy + (r.top - world.top) * scale,
    r.width * scale,
    r.height * scale,
  );

  Offset toCanvas(Offset p) => Offset(
    world.left + (p.dx - offset.dx) / scale,
    world.top + (p.dy - offset.dy) / scale,
  );
}

/// The part of the canvas the viewer currently shows, in canvas coordinates, for a pan/zoom [matrix] and the on-screen [viewportSize].
Rect visibleCanvasRect(Matrix4 matrix, Size viewportSize) {
  final s = matrix.getMaxScaleOnAxis();
  final t = matrix.getTranslation();
  return Rect.fromLTWH(
    -t.x / s,
    -t.y / s,
    viewportSize.width / s,
    viewportSize.height / s,
  );
}

/// A pan/zoom matrix with the same scale as [current] that puts canvas point [center] in the middle of the viewport.
Matrix4 matrixCenteredOn(Matrix4 current, Offset center, Size viewportSize) {
  final s = current.getMaxScaleOnAxis();
  return Matrix4(
    s,
    0,
    0,
    0,
    0,
    s,
    0,
    0,
    0,
    0,
    1,
    0,
    viewportSize.width / 2 - center.dx * s,
    viewportSize.height / 2 - center.dy * s,
    0,
    1,
  );
}

