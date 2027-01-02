import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_rag_search_config.dart';

void main() {
  test(
    'rag-search field updates preserve unknown top-level and retrieval keys',
    () {
      final original = <String, dynamic>{
        'knowledge': 'support',
        'customConnectorOption': {'enabled': true},
        'retrieval': {
          'method': 'bm25',
          'topK': 5,
          'futureRetrievalOption': 'keep',
        },
      };

      final withKnowledge = withRagSearchKnowledge(original, 'orders');
      final withMethod = withRagSearchMethod(withKnowledge, 'hybrid');
      final updated = withRagSearchTopK(withMethod, 12);

      expect(updated['knowledge'], 'orders');
      expect(updated['customConnectorOption'], {'enabled': true});
      expect(updated['retrieval'], {
        'method': 'hybrid',
        'topK': 12,
        'futureRetrievalOption': 'keep',
      });
      expect(original['knowledge'], 'support');
    },
  );

  test('empty knowledge removes only the knowledge key', () {
    final updated = withRagSearchKnowledge({
      'knowledge': 'support',
      'custom': 'preserve',
      'retrieval': {'method': 'vector'},
    }, '');

    expect(updated.containsKey('knowledge'), isFalse);
    expect(updated['custom'], 'preserve');
    expect(updated['retrieval'], {'method': 'vector'});
  });

  test(
    'document mutation targets parsed tool index and preserves other fields',
    () {
      final document = <String, dynamic>{
        'tools': [
          null,
          {
            'name': 'search',
            'type': 'rag-search',
            'config': {'old': true},
            'futureToolField': 'preserve',
          },
        ],
        'futureDocumentField': 7,
      };

      expect(
        updateBlueprintToolConfig(document, 0, {'knowledge': 'orders'}),
        isTrue,
      );
      final tool = (document['tools'] as List)[1] as Map;
      expect(tool['config'], {'knowledge': 'orders'});
      expect(tool['futureToolField'], 'preserve');
      expect(document['futureDocumentField'], 7);
      expect(updateBlueprintToolConfig(document, 1, {}), isFalse);

      final wrongType = <String, dynamic>{
        'tools': [
          {
            'name': 'request',
            'type': 'http',
            'config': {'url': 'https://example.invalid'},
          },
        ],
      };
      expect(
        updateBlueprintToolConfig(wrongType, 0, {'knowledge': 'wrong'}),
        isFalse,
      );
      expect((wrongType['tools'] as List).single['config'], {
        'url': 'https://example.invalid',
      });
    },
  );
}
