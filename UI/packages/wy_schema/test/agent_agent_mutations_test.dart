import 'package:flutter_test/flutter_test.dart';

import '../../wy_agent_plugin/lib/agent_blueprint/agent_agent_mutations.dart';

void main() {
  test(
    'updates only identity and behavior fields while preserving unknown keys',
    () {
      final document = <String, dynamic>{
        'id': 'support',
        'model': 'provider/model',
        'futureDocumentKey': {'keep': true},
        'options': {
          'futureOption': 'keep',
          'persona': {
            'role': 'Old role',
            'tone': 'Old tone',
            'language': 'Old language',
            'boundaries': ['Old boundary'],
            'futurePersonaKey': 42,
          },
        },
        'systemPrompt': 'Old prompt',
        'inputTemplate': '{{ input }}',
        'tools': [
          {
            'name': 'lookup',
            'type': 'http',
            'config': {'keep': true},
          },
        ],
      };

      updateBlueprintAgentBehavior(
        document,
        name: '  Support assistant  ',
        role: '  Support agent ',
        tone: 'Calm',
        language: 'English',
        boundaries: [' No guessing ', '', 'Protect private data'],
        systemPrompt: '  Answer with evidence.  ',
        inputTemplate: '  {{ input }}  ',
      );

      expect(document['name'], 'Support assistant');
      expect(document['model'], 'provider/model');
      expect(document['systemPrompt'], 'Answer with evidence.');
      expect(document['inputTemplate'], '{{ input }}');
      expect(document['futureDocumentKey'], {'keep': true});
      expect(document['tools'], [
        {
          'name': 'lookup',
          'type': 'http',
          'config': {'keep': true},
        },
      ]);
      final options = document['options'] as Map;
      expect(options['futureOption'], 'keep');
      final persona = options['persona'] as Map;
      expect(persona['role'], 'Support agent');
      expect(persona['tone'], 'Calm');
      expect(persona['language'], 'English');
      expect(persona['boundaries'], ['No guessing', 'Protect private data']);
      expect(persona['futurePersonaKey'], 42);
    },
  );

  test('removes only empty owned fields and preserves unrelated options', () {
    final document = <String, dynamic>{
      'name': 'Old',
      'options': {
        'persona': {'role': 'Old', 'custom': true},
        'memory': {'store': 'external'},
      },
      'systemPrompt': 'Old prompt',
      'inputTemplate': '{{ input }}',
    };

    updateBlueprintAgentBehavior(
      document,
      name: '',
      role: '',
      tone: '',
      language: '',
      boundaries: const [],
      systemPrompt: '',
      inputTemplate: '',
    );

    expect(document.containsKey('name'), isFalse);
    expect(document.containsKey('systemPrompt'), isFalse);
    expect(document.containsKey('inputTemplate'), isFalse);
    expect(document['options'], {
      'persona': {'custom': true},
      'memory': {'store': 'external'},
    });
  });

  test('leaves malformed options and persona containers untouched', () {
    final malformedOptions = {'name': 'Keep', 'options': 'legacy'};
    expect(
      updateBlueprintAgentBehavior(
        malformedOptions,
        name: 'Changed',
        role: 'Role',
        tone: '',
        language: '',
        boundaries: const [],
        systemPrompt: '',
        inputTemplate: '',
      ),
      isFalse,
    );
    expect(malformedOptions, {'name': 'Keep', 'options': 'legacy'});

    final malformedPersona = {
      'name': 'Keep',
      'options': {'persona': 'legacy'},
    };
    expect(
      updateBlueprintAgentBehavior(
        malformedPersona,
        name: 'Changed',
        role: 'Role',
        tone: '',
        language: '',
        boundaries: const [],
        systemPrompt: '',
        inputTemplate: '',
      ),
      isFalse,
    );
    expect(malformedPersona, {
      'name': 'Keep',
      'options': {'persona': 'legacy'},
    });
  });
}
