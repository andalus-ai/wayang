import 'surface_action.dart';
import 'surface_helper.dart';

sealed class SurfaceNode {
  const SurfaceNode();

  static List<SurfaceNode> _children(Object? raw, int depth, Budget b) => [
        if (raw is List)
          for (final c in raw)
            if (parse(c, depth + 1, b) case final n?) n,
      ];

  static SurfaceNode? parse(Object? raw, int depth, Budget b) {
    if (raw is! Map || depth > surfaceMaxDepth || ++b.nodes > surfaceMaxNodes) {
      return null;
    }
    switch (raw['_type']) {
      case 'text':
        return TextSurfaceNode(text(raw['text']),
            secondary: raw['secondary'] == true);
      case 'heading':
        final l = raw['level'];
        return HeadingSurfaceNode(
            text(raw['text']), l is num ? l.toInt().clamp(1, 6) : 1);
      case 'markdown':
        return TextSurfaceNode(
            text(raw['markdown'])); // shown as plain text: no links, no images
      case 'badge':
        return BadgeSurfaceNode(short(raw['label']),
            raw['variant'] is String ? raw['variant'] as String : 'neutral');
      case 'divider':
        return const DividerSurfaceNode();
      case 'metadata_row':
        return MetadataSurfaceNode(short(raw['label']), text(raw['value']));
      case 'provenance':
        final c = raw['confidence'];
        return ProvenanceSurfaceNode(
            short(raw['evidenceId']),
            text(raw['citation']),
            c is num ? c.toDouble().clamp(0.0, 1.0) : null);
      case 'card':
        return CardSurfaceNode(
            raw['title'] is String ? short(raw['title']) : null,
            _children(raw['children'], depth, b));
      case 'container':
        return ContainerSurfaceNode(_children(raw['children'], depth, b),
            row: raw['row'] == true);
      case 'list':
        return ListSurfaceNode(_children(raw['items'], depth, b),
            ordered: raw['ordered'] == true);
      case 'table':
        return TableSurfaceNode(
          [
            if (raw['headers'] is List)
              for (final h in raw['headers'] as List) short('$h')
          ].take(20).toList(),
          [
            if (raw['rows'] is List)
              for (final r in (raw['rows'] as List).take(200))
                if (r is List) [for (final c in r.take(20)) short('$c')],
          ],
        );
      case 'button':
        return ButtonSurfaceNode(
            short(raw['label']), SurfaceAction.parse(raw['action']),
            primary: raw['primary'] != false);
      default:
        // image, chart, artifact and anything unknown are not drawn: a visible note beats a silent gap, and nothing is fetched
        return TextSurfaceNode(
            '[Not shown: ${raw['_type'] is String ? short(raw['_type']) : 'unknown'} node]',
            secondary: true);
    }
  }
}

class TextSurfaceNode extends SurfaceNode {
  const TextSurfaceNode(this.text, {this.secondary = false});
  final String text;
  final bool secondary;
}

class HeadingSurfaceNode extends SurfaceNode {
  const HeadingSurfaceNode(this.text, this.level);
  final String text;
  final int level;
}

class BadgeSurfaceNode extends SurfaceNode {
  const BadgeSurfaceNode(this.label, this.variant);
  final String label;
  final String variant;
}

class DividerSurfaceNode extends SurfaceNode {
  const DividerSurfaceNode();
}

class MetadataSurfaceNode extends SurfaceNode {
  const MetadataSurfaceNode(this.label, this.value);
  final String label;
  final String value;
}

class ProvenanceSurfaceNode extends SurfaceNode {
  const ProvenanceSurfaceNode(this.evidenceId, this.citation, this.confidence);
  final String evidenceId;
  final String citation;
  final double? confidence;
}

class CardSurfaceNode extends SurfaceNode {
  const CardSurfaceNode(this.title, this.children);
  final String? title;
  final List<SurfaceNode> children;
}

class ContainerSurfaceNode extends SurfaceNode {
  const ContainerSurfaceNode(this.children, {this.row = false});
  final List<SurfaceNode> children;
  final bool row;
}

class ListSurfaceNode extends SurfaceNode {
  const ListSurfaceNode(this.items, {this.ordered = false});
  final List<SurfaceNode> items;
  final bool ordered;
}

class TableSurfaceNode extends SurfaceNode {
  const TableSurfaceNode(this.headers, this.rows);
  final List<String> headers;
  final List<List<String>> rows;
}

class ButtonSurfaceNode extends SurfaceNode {
  const ButtonSurfaceNode(this.label, this.action, {this.primary = true});
  final String label;
  final SurfaceAction action;
  final bool primary;
}
