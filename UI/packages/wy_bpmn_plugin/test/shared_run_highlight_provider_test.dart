import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_provider.dart' as editor;
import 'package:wy_bpmn_plugin/provider/run_highlight_provider.dart' as shared;

void main() {
  test('editor provider barrel re-exports the canonical shared providers', () {
    expect(editor.runHighlightProvider, same(shared.runHighlightProvider));
    expect(
      editor.activeBpmnDiagramIdProvider,
      same(shared.activeBpmnDiagramIdProvider),
    );
  });
}
