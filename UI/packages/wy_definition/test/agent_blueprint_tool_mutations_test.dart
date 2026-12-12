import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_blueprint_tool_mutations.dart';

void main() {
  test('metadata updates preserve connector config and unknown fields', () {
    final document = <String, dynamic>{
      'tools': [
        null,
        {
          'name': 'lookup',
          'type': 'http',
          'description': 'Find order',
          'needsApproval': false,
          'config': {
            'endpoint': 'https://example.invalid',
            'headers': {'x-tenant': 'ref'},
          },
          'futureToolField': {'preserve': true},
        },
      ],
      'futureDocumentField': {'preserve': true},
    };

    expect(
      updateBlueprintToolMetadata(
        document,
        index: 0,
        name: 'find-order',
        description: 'Find an order by reference',
        needsApproval: true,
      ),
      isTrue,
    );

    final tools = document['tools'] as List;
    expect(tools.first, isNull);
    final updated = tools[1] as Map;
    expect(updated['name'], 'find-order');
    expect(updated['description'], 'Find an order by reference');
    expect(updated['needsApproval'], isTrue);
    expect(updated['config'], {
      'endpoint': 'https://example.invalid',
      'headers': {'x-tenant': 'ref'},
    });
    expect(updated['futureToolField'], {'preserve': true});
    expect(document['futureDocumentField'], {'preserve': true});
  });

  test('removal targets the parsed entry and retains malformed entries', () {
    final document = <String, dynamic>{
      'tools': [null, {'name': 'first'}, 'ignored', {'name': 'second'}],
      'other': 'unchanged',
    };

    expect(removeBlueprintToolReference(document, 1), isTrue);
    expect(document['tools'], [null, {'name': 'first'}, 'ignored']);
    expect(document['other'], 'unchanged');
    expect(removeBlueprintToolReference(document, 9), isFalse);
  });
}
