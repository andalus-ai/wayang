import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_delegation_config.dart';

void main() {
  test(
    'updates only config.agent and preserves unknown tool and document fields',
    () {
      final document = <String, dynamic>{
        'tools': [
          null,
          {
            'name': 'delegate',
            'type': 'agent',
            'description': 'Call support',
            'config': {
              'agent': 'old-agent',
              'timeoutSeconds': 45,
              'futureConfig': {'keep': true},
            },
            'futureToolField': 'preserve',
          },
        ],
        'futureDocumentField': {'keep': true},
      };

      expect(updateBlueprintDelegationAgent(document, 0, 'new-agent'), isTrue);
      final tools = document['tools'] as List;
      expect(tools.first, isNull);
      final updated = tools[1] as Map;
      expect(updated['config'], {
        'agent': 'new-agent',
        'timeoutSeconds': 45,
        'futureConfig': {'keep': true},
      });
      expect(updated['futureToolField'], 'preserve');
      expect(document['futureDocumentField'], {'keep': true});
    },
  );

  test('creates config only for a valid agent tool', () {
    final document = <String, dynamic>{
      'tools': [
        {'name': 'delegate', 'type': 'agent'},
      ],
    };
    expect(updateBlueprintDelegationAgent(document, 0, 'support'), isTrue);
    expect(document['tools'], [
      {
        'name': 'delegate',
        'type': 'agent',
        'config': {'agent': 'support'},
      },
    ]);
  });

  test('rejects blank IDs, wrong tool types, malformed config and missing indexes atomically', () {
    final documents = [
      <String, dynamic>{
        'tools': [
          {
            'name': 'delegate',
            'type': 'agent',
            'config': {'keep': true},
          },
        ],
      },
      <String, dynamic>{
        'tools': [
          {
            'name': 'lookup',
            'type': 'http',
            'config': {'keep': true},
          },
        ],
      },
      <String, dynamic>{
        'tools': [
          {'name': 'delegate', 'type': 'agent', 'config': 'malformed'},
        ],
      },
    ];
    final before = documents
        .map(
          (doc) => {
            'tools': (doc['tools'] as List)
                .map(
                  (entry) =>
                      entry is Map ? Map<String, dynamic>.from(entry) : entry,
                )
                .toList(),
          },
        )
        .toList();

    expect(updateBlueprintDelegationAgent(documents[0], 0, '  '), isFalse);
    expect(updateBlueprintDelegationAgent(documents[1], 0, 'support'), isFalse);
    expect(updateBlueprintDelegationAgent(documents[2], 0, 'support'), isFalse);
    expect(updateBlueprintDelegationAgent(documents[0], 9, 'support'), isFalse);
    expect(documents, before);
  });
}
