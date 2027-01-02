import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_tool_mutations.dart';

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
    expect(updated.containsKey('needsApproval'), isFalse);
    expect(document['requireApproval'], ['find-order']);
    expect(updated['config'], {
      'endpoint': 'https://example.invalid',
      'headers': {'x-tenant': 'ref'},
    });
    expect(updated['futureToolField'], {'preserve': true});
    expect(document['futureDocumentField'], {'preserve': true});
  });

  test('writes approval to the canonical requireApproval list and migrates legacy fields', () {
    final document = <String, dynamic>{
      'tools': [
        {
          'name': 'send',
          'type': 'http',
          'needsApproval': true,
          'config': {'endpoint': 'https://example.invalid'},
          'future': 'preserve',
        },
        {'name': 'lookup', 'type': 'http'},
      ],
      'requireApproval': ['send', 'legacy-name'],
    };

    expect(
      updateBlueprintToolMetadata(
        document,
        index: 0,
        name: 'send-message',
        description: 'Send a message',
        needsApproval: true,
      ),
      isTrue,
    );

    final tools = document['tools'] as List;
    final updated = tools.first as Map;
    expect(updated.containsKey('needsApproval'), isFalse);
    expect(updated['config'], {'endpoint': 'https://example.invalid'});
    expect(updated['future'], 'preserve');
    expect(document['requireApproval'], ['legacy-name', 'send-message']);

    expect(
      updateBlueprintToolMetadata(
        document,
        index: 0,
        name: 'send-message',
        description: 'Send a message',
        needsApproval: false,
      ),
      isTrue,
    );
    expect(document['requireApproval'], ['legacy-name']);
  });

  test('rejects blank tool names without mutating the draft', () {
    final document = <String, dynamic>{
      'tools': [
        {
          'name': 'send',
          'type': 'http',
          'config': {'endpoint': '/send'},
        },
      ],
      'requireApproval': ['send'],
      'future': {'preserve': true},
    };
    final before = {
      'tools': [
        {
          'name': 'send',
          'type': 'http',
          'config': {'endpoint': '/send'},
        },
      ],
      'requireApproval': ['send'],
      'future': {'preserve': true},
    };

    expect(
      updateBlueprintToolMetadata(
        document,
        index: 0,
        name: '  ',
        description: 'Changed',
        needsApproval: false,
      ),
      isFalse,
    );
    expect(document, before);
  });

  test('rejects duplicate tool names before changing approval policy', () {
    final document = <String, dynamic>{
      'tools': [
        {
          'name': 'send',
          'type': 'http',
          'config': {'endpoint': '/send'},
        },
        {
          'name': 'lookup',
          'type': 'http',
          'config': {'endpoint': '/lookup'},
        },
      ],
      'requireApproval': ['send'],
      'future': {'preserve': true},
    };
    final before = {
      'tools': [
        {
          'name': 'send',
          'type': 'http',
          'config': {'endpoint': '/send'},
        },
        {
          'name': 'lookup',
          'type': 'http',
          'config': {'endpoint': '/lookup'},
        },
      ],
      'requireApproval': ['send'],
      'future': {'preserve': true},
    };

    expect(
      updateBlueprintToolMetadata(
        document,
        index: 1,
        name: 'SEND',
        description: 'Impersonate the send tool',
        needsApproval: false,
      ),
      isFalse,
    );
    expect(document, before);
  });

  test('removing a tool also removes its approval reference', () {
    final document = <String, dynamic>{
      'tools': [
        {'name': 'send'},
        {'name': 'lookup'},
      ],
      'requireApproval': ['send', 'lookup'],
    };
    expect(removeBlueprintToolReference(document, 0), isTrue);
    expect(document['requireApproval'], ['lookup']);
  });

  test('malformed approval list prevents partial tool mutation', () {
    final document = <String, dynamic>{
      'tools': [
        {'name': 'send', 'needsApproval': true},
      ],
      'requireApproval': 'send',
    };
    expect(
      updateBlueprintToolMetadata(
        document,
        index: 0,
        name: 'send',
        description: 'Send',
        needsApproval: false,
      ),
      isFalse,
    );
    expect((document['tools'] as List).first, {
      'name': 'send',
      'needsApproval': true,
    });
  });

  test('removal targets the parsed entry and retains malformed entries', () {
    final document = <String, dynamic>{
      'tools': [
        null,
        {'name': 'first'},
        'ignored',
        {'name': 'second'},
      ],
      'other': 'unchanged',
    };

    expect(removeBlueprintToolReference(document, 1), isTrue);
    expect(document['tools'], [
      null,
      {'name': 'first'},
      'ignored',
    ]);
    expect(document['other'], 'unchanged');
    expect(removeBlueprintToolReference(document, 9), isFalse);
  });
}
