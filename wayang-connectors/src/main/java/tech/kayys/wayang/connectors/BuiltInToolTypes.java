package tech.kayys.wayang.connectors;

import java.util.List;
import java.util.Map;

import tech.kayys.wayang.runtime.ToolCatalog;
import tech.kayys.wayang.runtime.ToolType;

/**
 * Authoring metadata for the built-in connectors that agents commonly use as tools. Only connectors whose configuration is described here
 * have a starting tool; every other registered connector is still listed by name (see {@link ToolCatalog}). Add an entry when a connector's
 * config is stable enough to suggest, and keep credentials out of templates ({@code ${secret:NAME}} only).
 */
public final class BuiltInToolTypes {

    private BuiltInToolTypes() {
    }

    public static List<ToolType> all() {
        return List.of(
                new ToolType("http", "HTTP request", "Call a web API (GET, POST, PUT, PATCH, DELETE) and return the status and body.", "Web", "http", null,
                        new ToolType.Template("call_api", "Call the API and return its response.",
                                Map.of("url", "https://api.example.com/items", "method", "GET", "timeoutMs", 10000),
                                Map.of("type", "object",
                                        "properties", Map.of("query", Map.of("type", "object", "description", "Query-string parameters as name/value pairs")),
                                        "required", List.of()))),
                new ToolType("mcp", "MCP server tool", "Call a tool on a Model Context Protocol server (streamable HTTP).", "Agents", "extension", null,
                        new ToolType.Template("mcp_tool", "Call a tool on an MCP server.",
                                Map.of("url", "https://mcp.example.com/mcp", "operation", "callTool", "tool", "tool-name",
                                        "headers", Map.of("Authorization", "Bearer ${secret:MCP_TOKEN}")),
                                Map.of("type", "object",
                                        "properties", Map.of("input", Map.of("type", "string", "description", "What to ask the tool")),
                                        "required", List.of("input")))));
    }
}
