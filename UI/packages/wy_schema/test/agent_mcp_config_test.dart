import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_mcp_config.dart';

void main() {
  test('MCP field mutations preserve unknown config and nested values', () {
    final original = <String, dynamic>{
      'url': 'https://old.example/mcp',
      'custom': {'keep': true},
      'parameters': {'old': 'schema'},
    };

    final next = withBlueprintMcpUrl(original, ' https://new.example/mcp ');
    expect(next['url'], 'https://new.example/mcp');
    expect(next['custom'], {'keep': true});
    expect(next['parameters'], {'old': 'schema'});

    final operation = withBlueprintMcpOperation(next, 'listTools');
    final tool = withBlueprintMcpTool(operation, 'lookup');
    final fail = withBlueprintMcpFailOnError(tool, false);
    expect(fail['operation'], 'listTools');
    expect(fail['tool'], 'lookup');
    expect(fail['failOnToolError'], false);
    expect(fail['custom'], {'keep': true});
    expect(
      withBlueprintMcpFailOnError(fail, true).containsKey('failOnToolError'),
      isFalse,
    );
    expect(
      withBlueprintMcpOperation(operation, 'callTool').containsKey('operation'),
      isFalse,
    );
  });

  test('imported input schema is detached and replaces only parameters', () {
    final schema = <String, dynamic>{
      'type': 'object',
      'properties': {
        'query': {'type': 'string'},
      },
    };
    final updated = withBlueprintMcpInputSchema({
      'custom': 'preserve',
      'parameters': {'old': true},
    }, schema);
    schema['properties']['query']['type'] = 'integer';
    expect(updated['custom'], 'preserve');
    expect(
      (updated['parameters'] as Map)['properties']['query']['type'],
      'string',
    );
  });

  test('updates only the selected parsed MCP tool and preserves other document data', () {
    final document = <String, dynamic>{
      'future': {'keep': true},
      'tools': [
        'malformed',
        {
          'name': 'search',
          'type': 'mcp',
          'config': {'old': true},
          'futureToolKey': 7,
        },
        {'name': 'http', 'type': 'http', 'config': {}},
      ],
    };

    expect(
      updateBlueprintMcpToolConfig(document, 0, {
        'url': 'https://example.test',
      }),
      isTrue,
    );
    expect((document['tools'] as List)[1], {
      'name': 'search',
      'type': 'mcp',
      'config': {'url': 'https://example.test'},
      'futureToolKey': 7,
    });
    expect(
      updateBlueprintMcpToolConfig(document, 1, {'url': 'ignored'}),
      isFalse,
    );
    expect(document['future'], {'keep': true});
  });
}
