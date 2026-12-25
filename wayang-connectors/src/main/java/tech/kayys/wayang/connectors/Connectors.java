package tech.kayys.wayang.connectors;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import tech.kayys.wayang.runtime.ServiceHandler;

/** The connector set a deployment gets out of the box. */
public final class Connectors {

    private Connectors() {
    }

    /** {@code http} with the strict SSRF guard. */
    public static Map<String, ServiceHandler.Connector> defaults() {
        return defaults(UrlGuard.strict());
    }

    public static Map<String, ServiceHandler.Connector> defaults(UrlGuard guard) {
        return defaults(guard, tech.kayys.wayang.runtime.Extensions.none());
    }

    /** Built-ins plus the connectors contributed by extensions (a name clash fails). */
    public static Map<String, ServiceHandler.Connector> defaults(UrlGuard guard,
            tech.kayys.wayang.runtime.Extensions ext) {
        return ext.mergeConnectors(builtIn(guard));
    }

    private static Map<String, ServiceHandler.Connector> builtIn(UrlGuard guard) {
        Map<String, ServiceHandler.Connector> m = new LinkedHashMap<>();
        m.put("http", new HttpConnector(guard));
        m.put("telegram", new Telegram.Sender(guard));
        m.put("slack", new Slack.Sender(guard));
        m.put("whatsapp", new WhatsApp.Sender(guard));
        m.put("gmail", new Gmail.AgentTools(guard));
        m.put("smtp", new Smtp.Sender(guard));
        m.put("discord", new Discord.Sender(guard));
        m.put("teams", new Teams.Sender(guard));
        m.put("github", new GitHub.Sender(guard));
        m.put("notion", new Notion.Sender(guard));
        m.put("gcal", new GoogleApis.Calendar(guard));
        m.put("gsheets", new GoogleApis.Sheets(guard));
        m.put("twilio", new Twilio.Sender(guard));
        m.put("resend", new Resend.Sender(guard));
        m.put("airtable", new Airtable.Sender(guard));
        m.put("todoist", new Todoist.Sender(guard));
        m.put("linear", new Linear.Sender(guard));
        m.put("trello", new Trello.Sender(guard));
        m.put("soap", new Soap.Client(guard));
        m.put("mcp", new Mcp.Client(guard));
        m.put("script", new ScriptConnector());
        m.put("graphql", new GraphQl.Client(guard));
        m.put("a2a", new A2a.Client(guard));
        m.put("grpc", new Grpc.Client(guard));
        m.put("websocket", new WebSocketClient(guard));
        m.put("notes", Notes.fromEnvironment());
        return m;
    }

    /** Built-in versioned operation descriptors exposed by connector implementations. */
    public static java.util.List<tech.kayys.wayang.runtime.ToolOperationDescriptor> toolOperations() {
        return java.util.stream.Stream.concat(Gmail.toolOperations().stream(), GoogleApis.toolOperations().stream()).toList();
    }

    /** The tool types for the registered connectors: built-in metadata plus what the extensions contribute (see {@link tech.kayys.wayang.runtime.ToolCatalog}). */
    public static java.util.List<tech.kayys.wayang.runtime.ToolType> toolTypes(Map<String, ServiceHandler.Connector> registered,
            tech.kayys.wayang.runtime.Extensions ext) {
        java.util.Set<String> names = new java.util.LinkedHashSet<>(registered.keySet());
        names.add(BuiltInToolTypes.AGENT); // provided by the release runtime, not a registered connector
        return tech.kayys.wayang.runtime.ToolCatalog.build(names, BuiltInToolTypes.all(), ext);
    }

    /** Pollers for triggers, by name. */
    public static Map<String, tech.kayys.wayang.runtime.Poller> pollers(UrlGuard guard) {
        return pollers(guard, tech.kayys.wayang.runtime.Extensions.none());
    }

    public static Map<String, tech.kayys.wayang.runtime.Poller> pollers(UrlGuard guard,
            tech.kayys.wayang.runtime.Extensions ext) {
        return ext.mergePollers(builtInPollers(guard));
    }

    private static Map<String, tech.kayys.wayang.runtime.Poller> builtInPollers(UrlGuard guard) {
        Map<String, tech.kayys.wayang.runtime.Poller> m = new LinkedHashMap<>();
        m.put("telegram", new Telegram.Updates(guard));
        m.put("gmail", new Gmail.Inbox(guard));
        m.put("imap", new Imap.Inbox(guard));
        m.put("rss", new Rss.Feed(guard));
        return m;
    }

    public static Map<String, ServiceHandler.Connector> defaults(boolean allowPrivate, Set<String> allowedHosts) {
        return defaults(new UrlGuard(allowPrivate, allowedHosts));
    }

    /** Webhook providers for triggers of kind WEBHOOK with {@code auth} set to the provider's name. */
    public static Map<String, tech.kayys.wayang.runtime.WebhookProvider> webhookProviders() {
        return webhookProviders(tech.kayys.wayang.runtime.Extensions.none());
    }

    public static Map<String, tech.kayys.wayang.runtime.WebhookProvider> webhookProviders(
            tech.kayys.wayang.runtime.Extensions ext) {
        return ext.mergeWebhookProviders(builtInWebhooks());
    }

    private static Map<String, tech.kayys.wayang.runtime.WebhookProvider> builtInWebhooks() {
        Map<String, tech.kayys.wayang.runtime.WebhookProvider> m = new LinkedHashMap<>();
        m.put("slack", new Slack.Webhook());
        m.put("whatsapp", new WhatsApp.Webhook());
        m.put("github", new GitHubWebhook());
        return m;
    }
}
