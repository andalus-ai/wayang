package tech.kayys.wayang.connectors;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tech.kayys.wayang.runtime.ToolCatalog;
import tech.kayys.wayang.runtime.ToolType;

/**
 * Authoring metadata for the built-in connectors that agents commonly use as tools. Only connectors whose configuration is described here
 * have a starting tool; every other registered connector is still listed by name (see {@link ToolCatalog}). Add an entry when a connector's
 * config is stable enough to suggest, and keep credentials out of templates ({@code ${secret:NAME}} only).
 *
 * <p>Tools with outward side effects (mail, chat, issues) start out requiring a person's approval; the author can switch that off.
 * Allow-lists the connector requires ({@code allowedRepos}, {@code allowedRecipients}, ...) are placeholders the author must replace.
 */
public final class BuiltInToolTypes {

    private BuiltInToolTypes() {
    }

    private static Map<String, Object> param(String type, String description) {
        return Map.of("type", type, "description", description);
    }

    private static Map<String, Object> params(Map<String, Object> properties, String... required) {
        return Map.of("type", "object", "properties", properties, "required", List.of(required));
    }

    private static ToolType type(String type, String name, String description, String category, String icon, ToolType.Template t) {
        return new ToolType(type, name, description, category, icon, null, t);
    }

    public static List<ToolType> all() {
        Map<String, Object> mail = new LinkedHashMap<>();
        mail.put("to", param("string", "Recipient address"));
        mail.put("subject", param("string", "Subject line"));
        mail.put("text", param("string", "Plain-text body"));
        return List.of(
                type("http", "HTTP request", "Call a web API (GET, POST, PUT, PATCH, DELETE) and return the status and body.", "Web", "http",
                        new ToolType.Template("call_api", "Call the API and return its response.",
                                Map.of("url", "https://api.example.com/items", "method", "GET", "timeoutMs", 10000),
                                params(Map.of("query", param("object", "Query-string parameters as name/value pairs"))))),
                type("graphql", "GraphQL query", "Run one fixed GraphQL query; the model supplies the variables.", "Web", "graphql",
                        new ToolType.Template("graphql_query", "Look up an item by id.",
                                Map.of("url", "https://api.example.com/graphql", "query", "query($id: ID!) { item(id: $id) { id name } }"),
                                params(Map.of("id", param("string", "Item id")), "id"))),
                type("mcp", "MCP server tool", "Call a tool on a Model Context Protocol server (streamable HTTP).", "Agents", "extension",
                        new ToolType.Template("mcp_tool", "Call a tool on an MCP server.",
                                Map.of("url", "https://mcp.example.com/mcp", "operation", "callTool", "tool", "tool-name",
                                        "headers", Map.of("Authorization", "Bearer ${secret:MCP_TOKEN}")),
                                params(Map.of("input", param("string", "What to ask the tool")), "input"))),
                type("slack", "Slack message", "Post a message to a Slack channel as a bot.", "Chat", "slack",
                        new ToolType.Template("post_to_slack", "Post a message to a Slack channel.",
                                Map.of("botToken", "${secret:SLACK_BOT_TOKEN}"),
                                params(Map.of("channel", param("string", "Channel id, e.g. C0123456789"), "text", param("string", "Message text"),
                                        "threadTs", param("string", "Reply in this thread (optional)")), "channel", "text"), true)),
                type("telegram", "Telegram message", "Send a message to a fixed Telegram chat as a bot.", "Chat", "telegram",
                        new ToolType.Template("send_telegram", "Send a message to the chat.",
                                Map.of("botToken", "${secret:TELEGRAM_TOKEN}", "chatId", "123456789"),
                                params(Map.of("text", param("string", "Message text")), "text"), true)),
                type("github", "GitHub issue", "Create an issue in an allowed repository (other operations: comment, getIssue, listIssues).", "Developer", "github",
                        new ToolType.Template("create_issue", "Create a GitHub issue.",
                                Map.of("token", "${secret:GITHUB_TOKEN}", "allowedRepos", List.of("owner/repo"), "operation", "createIssue"),
                                params(Map.of("repo", param("string", "owner/name"), "title", param("string", "Issue title"),
                                        "body", param("string", "Issue body")), "repo", "title"), true)),
                type("smtp", "Send email (SMTP)", "Send mail through any SMTP server.", "Email", "mail",
                        new ToolType.Template("send_email", "Send an email.",
                                Map.of("host", "smtp.example.com", "port", 587, "security", "starttls", "username", "mailer",
                                        "password", "${secret:SMTP_PASSWORD}", "from", "agent@example.com"),
                                params(mail, "to", "subject", "text"), true)),
                type("resend", "Send email (Resend)", "Send mail through the Resend API to an allow-list of recipients.", "Email", "mail",
                        new ToolType.Template("send_email", "Send an email.",
                                Map.of("apiKey", "${secret:RESEND_API_KEY}", "from", "agent@example.com", "allowedRecipients", List.of("@example.com")),
                                params(mail, "to", "subject", "text"), true)),
                type("notion", "Notion page", "Add a row to an allowed Notion database (other operations: appendText, queryDatabase).", "Productivity", "notion",
                        new ToolType.Template("add_to_notion", "Add a page to the database.",
                                Map.of("token", "${secret:NOTION_TOKEN}", "operation", "createPage",
                                        "allowedDatabases", List.of("00000000000000000000000000000000")),
                                params(Map.of("databaseId", param("string", "Database id"), "title", param("string", "Page title"),
                                        "text", param("string", "Page text")), "databaseId", "title"), true)));
    }
}
