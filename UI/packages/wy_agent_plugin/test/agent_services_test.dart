import 'package:flutter_test/flutter_test.dart';

import '../../wy_agent_core/lib/agent/agent_services.dart';
import '../../wy_agent_core/lib/agent/tool_type_infoe.dart';

void main() {
  group('fallbackToolTypes', () {
    test('provides connector types when the server catalog is unavailable', () {
      final types = fallbackToolTypes();

      expect(types, isNotEmpty);
      expect(types.map((type) => type.type), contains('http'));
      expect(types.map((type) => type.type), contains('rag-search'));
    });

    test('keeps common tool templates attached to their connector types', () {
      final types = fallbackToolTypes();
      final http = types.singleWhere((type) => type.type == 'http');
      final rag = types.singleWhere((type) => type.type == 'rag-search');

      expect(http, isA<ToolTypeInfo>());
      expect(http.template?.type, 'http');
      expect(rag.template?.type, 'rag-search');
    });
  });
}
