import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/bpmn_mapper.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_controller.dart';

import 'support/fake_bpmn_repository.dart';

BpmnController _controller() => BpmnController(FakeBpmnRepository(), '');

void main() {
  test('note add, edit, drag and remove are undoable', () {
    final c = _controller();
    final id = c.addNote(100, 50);
    c.updateNoteText(id, 'check the limits');
    c.updateNoteText(id, 'check the limits');
    c.beginNoteDrag();
    c.dragNote(id, 150, 80);
    c.dragNote(id, 200, 90);
    expect((c.state.diagram.notes[id]!.x, c.state.diagram.notes[id]!.y), (200, 90));
    c.undo();
    expect((c.state.diagram.notes[id]!.x, c.state.diagram.notes[id]!.y), (100, 50));
    c.undo();
    expect(c.state.diagram.notes[id]!.text, '');
    c.removeNote(id);
    expect(c.state.diagram.notes, isEmpty);
    c.undo();
    expect(c.state.diagram.notes.containsKey(id), isTrue);
    c.dispose();
  });

  test('note text is capped', () {
    final c = _controller();
    final id = c.addNote(0, 0);
    c.updateNoteText(id, 'x' * 5000);
    expect(c.state.diagram.notes[id]!.text.length, BpmnNote.maxText);
    c.dispose();
  });

  test('notes round-trip only through studio metadata', () {
    final d = BpmnDiagram.empty.putNote(const BpmnNote(id: 'n1', x: 10, y: 20, text: 'hello'));
    final doc = bpmnToDocument(d);
    expect(((doc['studio'] as Map)['meta'] as Map)['notes'], [
      {'id': 'n1', 'x': 10.0, 'y': 20.0, 'text': 'hello'},
    ]);
    expect(doc.containsKey('notes'), isFalse);
    expect(bpmnFromDocument(doc).notes['n1']!.text, 'hello');
    expect(((bpmnToDocument(BpmnDiagram.empty)['studio'] as Map)['meta'] as Map).containsKey('notes'), isFalse);
  });

  test('malformed notes are skipped and oversized text is capped', () {
    final doc = bpmnToDocument(BpmnDiagram.empty);
    ((doc['studio'] as Map)['meta'] as Map)['notes'] = [
      {'id': 'ok', 'x': 1, 'y': 2, 'text': 'fine'},
      {'id': 5, 'x': 1, 'y': 2}, {'id': 'nox', 'y': 2}, 'junk',
      {'id': 'long', 'x': 0, 'y': 0, 'text': 'y' * 5000},
    ];
    final back = bpmnFromDocument(doc);
    expect(back.notes.keys.toSet(), {'ok', 'long'});
    expect(back.notes['long']!.text.length, BpmnNote.maxText);
  });
}
