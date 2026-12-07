import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_agent_plugin/mcp/mcp_host.dart';
import 'package:wy_agent_plugin/mcp/mcp_models.dart';

class _FakeMcpHost implements McpHost {
  const _FakeMcpHost();
  @override
  Future<List<McpServerInfo>> listServers() async => const [
        McpServerInfo(
          id: 'pets',
          title: 'Pets',
          baseUrl: 'https://pets.example',
          endpoint: '/mcp/pets',
          tools: [],
          warnings: [],
          security: [],
        ),
      ];
  @override
  Future<McpServerInfo> getServer(String id) async =>
      (await listServers()).single;
  @override
  Future<McpServerInfo> previewServer(Map<String, dynamic> request) async =>
      (await listServers()).single;
  @override
  Future<McpServerInfo> createServer(String id, Map<String, dynamic> request) async =>
      (await listServers()).single;
  @override
  Future<McpServerInfo> refreshServer(String id) async =>
      (await listServers()).single;
  @override
  Future<void> deleteServer(String id) async {}
}

void main() {
  test('host provider requires composition by the containing application', () {
    expect(() => ProviderContainer().read(mcpHostProvider), throwsStateError);
  });

  test('plugin consumes a typed catalog through its host contract', () async {
    final container = ProviderContainer(
      overrides: [mcpHostProvider.overrideWith((ref) => const _FakeMcpHost())],
    );
    addTearDown(container.dispose);
    expect((await container.read(mcpHostProvider).listServers()).single.id, 'pets');
  });
}
