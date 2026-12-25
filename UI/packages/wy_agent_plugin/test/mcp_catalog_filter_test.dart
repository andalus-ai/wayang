import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_agent_plugin/mcp/mcp_screen.dart';
import 'package:wy_agent_plugin/mcp/mcp_models.dart';

McpServerInfo server(String id, String title, String baseUrl) => McpServerInfo(
      id: id,
      title: title,
      baseUrl: baseUrl,
      endpoint: '/mcp/$id',
      tools: const [],
      warnings: const [],
      security: const [],
    );

McpToolInfo tool({
  required String name,
  String description = '',
  bool readOnly = false,
  bool destructive = false,
  List<String> args = const [],
}) =>
    McpToolInfo(
      name: name,
      description: description,
      readOnly: readOnly,
      destructive: destructive,
      args: args,
    );

void main() {
  group('McpToolRiskSummary', () {
    test('counts read-only, destructive and remaining tools conservatively', () {
      final summary = McpToolRiskSummary.fromTools([
        tool(name: 'get', readOnly: true),
        tool(name: 'create'),
        tool(name: 'delete', destructive: true),
        tool(name: 'unknown'),
      ]);

      expect(summary.total, 4);
      expect(summary.readOnly, 1);
      expect(summary.writes, 2);
      expect(summary.destructive, 1);
    });

    test('read-only annotation takes precedence over destructive hint', () {
      final summary = McpToolRiskSummary.fromTools([
        tool(name: 'odd', readOnly: true, destructive: true),
      ]);

      expect(summary.readOnly, 1);
      expect(summary.writes, 0);
      expect(summary.destructive, 0);
    });

    test('handles an empty catalog', () {
      final summary = McpToolRiskSummary.fromTools(const []);
      expect(summary.total, 0);
      expect(summary.readOnly, 0);
      expect(summary.writes, 0);
      expect(summary.destructive, 0);
    });
  });


  group('filterMcpServers', () {
    final servers = [
      server('pets', 'Pet service', 'https://pets.example'),
      server('billing', 'Billing API', 'https://billing.example'),
    ];

    test('matches id, title and base URL case-insensitively', () {
      expect(filterMcpServers(servers, query: 'PET').map((s) => s.id), ['pets']);
      expect(filterMcpServers(servers, query: 'billing api').map((s) => s.id), ['billing']);
      expect(filterMcpServers(servers, query: 'PETS.EXAMPLE').map((s) => s.id), ['pets']);
    });

    test('returns all servers for an empty query and none for no match', () {
      expect(filterMcpServers(servers), hasLength(2));
      expect(filterMcpServers(servers, query: 'unknown'), isEmpty);
    });
  });

  group('filterMcpTools', () {
    final tools = [
      tool(name: 'listPets', description: 'List pet records', readOnly: true),
      tool(name: 'createPet', description: 'Create a pet', args: ['name']),
      tool(name: 'deletePet', description: 'Permanently remove a pet', destructive: true),
    ];

    test('searches names, descriptions and argument names', () {
      expect(filterMcpTools(tools, query: 'CREATE').map((t) => t.name), ['createPet']);
      expect(filterMcpTools(tools, query: 'permanently').map((t) => t.name), ['deletePet']);
      expect(filterMcpTools(tools, query: 'name').map((t) => t.name), ['createPet']);
    });

    test('filters by operation risk annotation', () {
      expect(filterMcpTools(tools, scope: McpToolScope.readOnly).map((t) => t.name), ['listPets']);
      expect(filterMcpTools(tools, scope: McpToolScope.writes).map((t) => t.name), ['createPet']);
      expect(filterMcpTools(tools, scope: McpToolScope.destructive).map((t) => t.name), ['deletePet']);
    });

    test('combines search and scope', () {
      expect(
        filterMcpTools(tools, query: 'pet', scope: McpToolScope.destructive).map((t) => t.name),
        ['deletePet'],
      );
    });
  });
}
