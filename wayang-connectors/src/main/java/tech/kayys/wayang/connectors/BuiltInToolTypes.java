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

    /**
     * The tool type that calls another saved agent of the same release (docs/architecture/AGENT-AS-TOOL.md). It is not a connector in the
     * registry: the release runtime provides it, so the catalog lists it next to the connectors.
     */
    public static final String AGENT = "agent";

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
                type(AGENT, "Call another agent", "Ask another saved agent of this project and use its answer. It runs as a fresh conversation with its own "
                        + "prompt, persona and guardrails, within the caller's time and depth limits. Agents that ask for approval cannot be called yet.",
                        "Agents", "smart_toy",
                        new ToolType.Template("ask_agent", "Ask the agent and return its answer.",
                                Map.of("agent", ""), // the author picks the agent; an empty id is flagged until then
                                params(Map.of("prompt", param("string", "What to ask. Include everything the agent needs: it sees nothing else of this conversation"),
                                        "variables", param("object", "Optional values for the placeholders in the agent's system prompt")), "prompt"))),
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
                type("teams", "Microsoft Teams message", "Post a message to a Teams channel through a Workflows webhook.", "Chat", "teams",
                        new ToolType.Template("post_to_teams", "Post a message to the Teams channel.",
                                Map.of("webhookUrl", "${secret:TEAMS_WEBHOOK_URL}"),
                                params(Map.of("title", param("string", "Card title (optional)"), "text", param("string", "Message text")), "text"), true)),
                type("discord", "Discord message", "Post a message to a Discord channel through a webhook (mentions are suppressed).", "Chat", "discord",
                        new ToolType.Template("post_to_discord", "Post a message to the Discord channel.",
                                Map.of("webhookUrl", "${secret:DISCORD_WEBHOOK_URL}"),
                                params(Map.of("text", param("string", "Message text, at most 2000 characters")), "text"), true)),
                type("twilio", "SMS (Twilio)", "Send an SMS or WhatsApp message through Twilio to an allow-list of numbers.", "Chat", "sms",
                        new ToolType.Template("send_sms", "Send a text message.",
                                Map.of("accountSid", "${secret:TWILIO_ACCOUNT_SID}", "authToken", "${secret:TWILIO_AUTH_TOKEN}", "from", "+15550100000",
                                        "allowedTo", List.of("+15550100001")),
                                params(Map.of("to", param("string", "Number in E.164 form"), "body", param("string", "Message, at most 1600 characters")),
                                        "to", "body"), true)),
                type("gmail", "Gmail search", "Search a Gmail mailbox (read-only; the send and read operations are separate tools).", "Email", "mail",
                        new ToolType.Template("search_mail", "Search the mailbox and return matching messages.",
                                Map.of("accessToken", "${secret:oauth.gmail}", "operation", "search"),
                                params(Map.of("q", param("string", "Gmail search query, e.g. from:alice newer_than:7d"),
                                        "max", param("integer", "How many messages at most")), "q"))),
                type("airtable", "Airtable record", "Create a record in an allowed Airtable table (other operations: updateRecord, listRecords).", "Productivity", "airtable",
                        new ToolType.Template("add_airtable_record", "Add a record to the table.",
                                Map.of("token", "${secret:AIRTABLE_TOKEN}", "operation", "createRecord", "allowedTables", List.of("appXXXXXXXXXXXXXX/Tasks")),
                                params(Map.of("baseId", param("string", "Base id, appXXXXXXXXXXXXXX"), "table", param("string", "Table name"),
                                        "fields", param("object", "Field name/value pairs")), "baseId", "table", "fields"), true)),
                type("todoist", "Todoist task", "Create a task in an allowed Todoist project (other operations: listTasks, closeTask).", "Productivity", "todoist",
                        new ToolType.Template("add_task", "Add a task to the project.",
                                Map.of("token", "${secret:TODOIST_TOKEN}", "operation", "createTask", "allowedProjects", List.of("2200000000")),
                                params(Map.of("projectId", param("string", "Project id"), "content", param("string", "Task title"),
                                        "dueString", param("string", "Due date in words, e.g. tomorrow 9am (optional)")), "projectId", "content"), true)),
                type("linear", "Linear issue", "Create an issue in an allowed Linear team (other operations: comment, listIssues).", "Developer", "linear",
                        new ToolType.Template("create_linear_issue", "Create a Linear issue.",
                                Map.of("token", "${secret:LINEAR_API_KEY}", "operation", "createIssue",
                                        "allowedTeams", List.of("00000000-0000-0000-0000-000000000000")),
                                params(Map.of("teamId", param("string", "Team id"), "title", param("string", "Issue title"),
                                        "description", param("string", "Issue description")), "teamId", "title"), true)),
                type("trello", "Trello card", "Create a card on an allowed Trello list (other operation: listCards).", "Productivity", "trello",
                        new ToolType.Template("add_card", "Add a card to the list.",
                                Map.of("apiKey", "${secret:TRELLO_API_KEY}", "token", "${secret:TRELLO_TOKEN}", "operation", "createCard",
                                        "allowedLists", List.of("000000000000000000000000")),
                                params(Map.of("listId", param("string", "List id"), "name", param("string", "Card title"),
                                        "desc", param("string", "Card description")), "listId", "name"), true)),
                type("notion", "Notion page", "Add a row to an allowed Notion database (other operations: appendText, queryDatabase).", "Productivity", "notion",
                        new ToolType.Template("add_to_notion", "Add a page to the database.",
                                Map.of("token", "${secret:NOTION_TOKEN}", "operation", "createPage",
                                        "allowedDatabases", List.of("00000000000000000000000000000000")),
                                params(Map.of("databaseId", param("string", "Database id"), "title", param("string", "Page title"),
                                        "text", param("string", "Page text")), "databaseId", "title"), true)));
    }
}
