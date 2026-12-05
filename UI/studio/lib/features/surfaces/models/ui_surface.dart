import 'surface_helper.dart';
import 'surface_node.dart';

/// A declarative UI surface (the A2UI wire format Wayang's server validates at `POST /api/v1/ui/surfaces/validate`). The model is data
/// only: no widgets, no callbacks. [UiSurface.parse] is tolerant on purpose, so an old or odd document shows what it can instead of
/// failing, and it keeps its own depth/size limits so it is safe even on a surface the server did not check.
class UiSurface {
  const UiSurface({required this.id, required this.title, required this.root});

  final String id;
  final String title;
  final SurfaceNode root;

  /// The surface in [json], or null when it is not one (no object, no root node).
  static UiSurface? parse(Object? json) {
    if (json is! Map) return null;
    final budget = Budget();
    final root = SurfaceNode.parse(json['rootNode'], 1, budget);
    if (root == null) return null;
    return UiSurface(
        id: short(json['id']), title: short(json['title']), root: root);
  }
}
