import 'package:flutter_test/flutter_test.dart';

import '../lib/definitions/definition_draft_session.dart';

void main() {
  group('DefinitionDraftSession', () {
    late DefinitionDraftSession session;

    setUp(() => session = DefinitionDraftSession());
    tearDown(() => session.dispose());

    test('load establishes a clean baseline and revision', () {
      session.load(id: 'support', text: '{"name":"Support"}', revision: 4);

      expect(session.definitionId, 'support');
      expect(session.revision, 4);
      expect(session.isDirty, isFalse);
    });

    test('edits are dirty and saving acknowledges only submitted snapshot', () {
      session.load(id: 'support', text: '{"name":"Support"}', revision: 4);
      session.controller.text = '{"name":"Support v2"}';
      final submitted = session.snapshot();

      session.controller.text = '{"name":"Support v3"}';
      expect(session.markSaved(submitted, revision: 5), isTrue);

      expect(session.revision, 5);
      expect(session.baseline, '{"name":"Support v2"}');
      expect(session.isDirty, isTrue);
    });

    test('snapshot cannot overwrite a different definition', () {
      session.load(id: 'support', text: '{}', revision: 1);
      final submitted = session.snapshot();
      session.load(id: 'billing', text: '{}', revision: 2);

      expect(session.markSaved(submitted, revision: 3), isFalse);
      expect(session.definitionId, 'billing');
      expect(session.revision, 2);
    });

    test(
      'save response cannot replace a reloaded version of same definition',
      () {
        session.load(id: 'support', text: '{"name":"Old"}', revision: 1);
        final submitted = session.snapshot();
        session.load(id: 'support', text: '{"name":"Reloaded"}', revision: 2);

        expect(session.markSaved(submitted, revision: 3), isFalse);
        expect(session.revision, 2);
        expect(session.baseline, '{"name":"Reloaded"}');
        expect(session.isDirty, isFalse);
      },
    );

    test('validation snapshot becomes stale after an edit', () {
      session.load(id: 'support', text: '{}', revision: 1);
      final validated = session.snapshot();

      expect(session.isCurrent(validated), isTrue);
      session.controller.text = '{"changed":true}';
      expect(session.isCurrent(validated), isFalse);
    });

    test('new definitions begin dirty and preserve their id', () {
      session.startNew(id: 'new-agent', text: '{"name":"New"}');

      expect(session.definitionId, 'new-agent');
      expect(session.revision, isNull);
      expect(session.isDirty, isTrue);
    });
  });
}
