import 'package:flutter_test/flutter_test.dart';

import '../../wy_agent_core/lib/agent/agent_tool_form.dart';
import '../../wy_agent_core/lib/agent/tool_type_infoe.dart';

void main() {
  group('ToolTypeInfo', () {
    test('parses server metadata and preserves a configured template', () {
      final type = ToolTypeInfo.fromJson({
        'type': 'crm-lookup',
        'displayName': 'CRM lookup',
        'description': 'Find a customer',
        'category': 'CRM',
        'source': 'extension:crm',
        'template': {
          'name': 'find_customer',
          'description': 'Find a customer by email',
          'needsApproval': true,
          'config': {'endpoint': '/customers'},
          'parameters': {
            'type': 'object',
            'properties': {
              'email': {'type': 'string'},
            },
          },
        },
      });

      expect(type, isNotNull);
      expect(type!.label, 'CRM lookup');
      expect(type.category, 'CRM');
      expect(type.source, 'extension:crm');
      expect(type.toTool(), isA<AgentToolForm>());
      expect(type.toTool().name, 'find_customer');
      expect(type.toTool().type, 'crm-lookup');
      expect(type.toTool().description, 'Find a customer by email');
      expect(type.toTool().needsApproval, isTrue);
      expect(type.toTool().config['endpoint'], '/customers');
      expect(type.toTool().config['parameters'], {
        'type': 'object',
        'properties': {
          'email': {'type': 'string'},
        },
      });
    });

    test('uses safe defaults for an untemplated connector type', () {
      final type = ToolTypeInfo.fromJson({'type': 'slack'});

      expect(type, isNotNull);
      expect(type!.label, 'slack');
      expect(type.category, 'Other');
      expect(type.source, 'built-in');
      expect(type.toTool().name, 'slack');
      expect(type.toTool().type, 'slack');
    });

    test('rejects malformed and empty connector descriptors', () {
      expect(ToolTypeInfo.fromJson(null), isNull);
      expect(ToolTypeInfo.fromJson('slack'), isNull);
      expect(ToolTypeInfo.fromJson({'type': ''}), isNull);
      expect(ToolTypeInfo.fromJson({'displayName': 'Slack'}), isNull);
    });
  });

  test('AgentToolForm keeps unknown connector configuration intact', () {
    final tool = AgentToolForm(
      name: 'lookup',
      type: 'http',
      config: {
        'endpoint': '/lookup',
        'vendorExtension': {'mode': 'strict'},
      },
      needsApproval: true,
    );

    expect(tool.name, 'lookup');
    expect(tool.type, 'http');
    expect(tool.config['vendorExtension'], {'mode': 'strict'});
    expect(tool.needsApproval, isTrue);
  });
}
