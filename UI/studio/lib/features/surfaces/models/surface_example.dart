/// A small surface to start from in the playground.
const String sampleSurfaceJson = '''{
  "id": "order-42",
  "title": "Order 42",
  "rootNode": {
    "_type": "card",
    "title": "Summary",
    "children": [
      {"_type": "metadata_row", "label": "Customer", "value": "Acme"},
      {"_type": "badge", "label": "Needs review", "variant": "warning"},
      {"_type": "table", "headers": ["Item", "Qty"], "rows": [["Widget", "3"], ["Gadget", "1"]]},
      {"_type": "provenance", "evidenceId": "doc-7", "citation": "Purchase order, page 2", "confidence": 0.82},
      {"_type": "button", "label": "Open runs", "action": {"_type": "navigate", "route": "/runs"}}
    ]
  }
}''';

/// The same idea in the A2UI standard-catalog shape (flat components by id), which the server also accepts.
const String sampleA2uiJson = '''{
  "id": "hello",
  "title": "Hello (A2UI)",
  "root": "col",
  "components": [
    {"id": "col", "component": {"Column": {"children": {"explicitList": ["h", "card"]}}}},
    {"id": "h", "component": {"Text": {"text": {"literalString": "Order 42"}, "usageHint": "h2"}}},
    {"id": "card", "component": {"Card": {"child": "row"}}},
    {"id": "row", "component": {"Row": {"children": {"explicitList": ["a", "b"]}}}},
    {"id": "a", "component": {"Text": {"text": {"literalString": "Customer: Acme"}}}},
    {"id": "b", "component": {"Text": {"text": {"literalString": "Needs review"}}}}
  ]
}''';
