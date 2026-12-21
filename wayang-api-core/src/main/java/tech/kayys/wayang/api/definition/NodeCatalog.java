package tech.kayys.wayang.api.definition;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tech.kayys.wayang.bpmn.ElementType;

/**
 * The Studio palette: one entry per BPMN element type with its category,
 * connection rules and a JSON-Schema for its {@code config} (plus the shared
 * execution-policy keys where they apply). The schemas describe what the
 * runtime handlers read; they are used to render forms and to give early,
 * precise validation errors.
 */
public final class NodeCatalog {

    public record Entry(String type, String label, String category, String description, boolean waits, int maxIncoming,
            int maxOutgoing, Map<String, Object> configSchema) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", type);
            m.put("label", label);
            m.put("category", category);
            m.put("description", description);
            m.put("waits", waits);
            m.put("maxIncoming", maxIncoming);
            m.put("maxOutgoing", maxOutgoing);
            m.put("configSchema", configSchema);
            return m;
        }
    }

    private static final Map<String, Object> DURATION = Map.of("type", "string", "pattern", "^P(?!$)(\\d+D)?(T(?=\\d)(\\d+H)?(\\d+M)?(\\d+(\\.\\d+)?S)?)?$",
            "description", "ISO-8601 duration, e.g. PT30S, PT5M, P1D");
    private static final Map<String, Object> EXPRESSION = Map.of("type", "string", "description", "Expression in the Wayang expression language");

    private static final Map<String, Object> POLICY = Map.of(
            "retries", Map.of("type", "integer", "minimum", 0, "maximum", 10, "description", "Extra attempts after the first failure"),
            "retryDelay", DURATION,
            "retryMaxDelay", DURATION,
            "retryBackoff", Map.of("type", "number", "minimum", 1, "maximum", 10),
            "timeout", DURATION,
            "onError", Map.of("enum", List.of("fail", "continue"), "description", "continue turns the failure into failed=true outputs"));

    private static final List<Entry> ENTRIES = build();

    private NodeCatalog() {
    }

    public static List<Entry> entries() {
        return ENTRIES;
    }

    public static Entry entry(ElementType t) {
        return ENTRIES.stream().filter(e -> e.type().equals(t.name())).findFirst().orElseThrow();
    }

    /** Problems with a node's config against its schema, empty when fine. Unknown keys are reported. */
    public static List<String> validateConfig(ElementType t, Map<String, Object> config) {
        Map<String, Object> c = config == null ? Map.of() : config;
        List<String> problems = JsonSchemaLite.validate(entry(t).configSchema(), c);
        if (c.get("wayang.component.id") instanceof String id && !id.isBlank()) {
            // a node bound to a catalogue component is dispatched by that id, so the legacy required keys (connector, decision, ...) do not apply
            problems = problems.stream().filter(x -> !x.matches("\\$: '[^']+' is required")).toList();
        }
        return problems;
    }

    /** Insertion-ordered map from alternating keys and values (Map.of stops at 10 pairs). */
    private static Map<String, Object> m(Object... kv) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            out.put((String) kv[i], kv[i + 1]);
        }
        return out;
    }

    private static Map<String, Object> obj(List<String> required, Map<String, Object> props, boolean withPolicy) {
        Map<String, Object> all = new LinkedHashMap<>(props);
        if (withPolicy) {
            all.putAll(POLICY);
        }
        // Reserved component binding metadata is part of every node's config contract.
        // The runtime validates the values against the active profile's component registry.
        all.put("wayang.component.id", Map.of("type", "string", "minLength", 1,
                "pattern", "^[a-z][a-z0-9]*(?:[.-][a-z0-9]+)+$",
                "description", "Optional explicit runtime component ID from the Component Catalog"));
        all.put("wayang.component.version", Map.of("type", "string", "minLength", 1,
                "description", "Optional exact component version pin"));
        all.put("wayang.component.operation", Map.of("type", "string", "minLength", 1, "maxLength", 128,
                "description", "Optional component operation; defaults to execute"));
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("type", "object");
        s.put("properties", all);
        s.put("additionalProperties", false);
        if (!required.isEmpty()) {
            s.put("required", required);
        }
        return s;
    }

    private static List<Entry> build() {
        List<Entry> l = new ArrayList<>();
        Map<String, Object> none = obj(List.of(), Map.of(), false);
        l.add(new Entry("START_EVENT", "Start", "Events", "Where a run begins", false, 0, 1, none));
        l.add(new Entry("END_EVENT", "End", "Events", "Where a path ends", false, Integer.MAX_VALUE, 0, none));
        l.add(new Entry("EXCLUSIVE_GATEWAY", "Exclusive gateway (XOR)", "Gateways", "First matching condition wins, else the default flow", false,
                Integer.MAX_VALUE, Integer.MAX_VALUE, none));
        l.add(new Entry("PARALLEL_GATEWAY", "Parallel gateway (AND)", "Gateways", "Splits into all flows and waits for all incoming on join", false,
                Integer.MAX_VALUE, Integer.MAX_VALUE, none));
        l.add(new Entry("INCLUSIVE_GATEWAY", "Inclusive gateway (OR)", "Gateways", "Takes every flow whose condition holds", false,
                Integer.MAX_VALUE, Integer.MAX_VALUE, none));
        l.add(new Entry("SERVICE_TASK", "Service call", "Tasks", "Calls a named connector", false, Integer.MAX_VALUE, 1,
                obj(List.of("connector"), m(
                        "connector", Map.of("type", "string", "minLength", 1, "description", "Name of a registered connector, e.g. http"),
                        "inputs", Map.of("type", "object", "description", "Input name to expression (http: body, query, headers; mcp: the tool arguments)"),
                        "url", Map.of("type", "string", "description", "http: target URL"),
                        "method", Map.of("type", "string", "maxLength", 100, "pattern", "^[A-Za-z][A-Za-z0-9_.]*$", "description", "http: GET, POST, PUT, PATCH or DELETE (any case); grpc: the method name, e.g. GetOrder"),
                        "user", Map.of("type", "string", "description", "sql, jdbc poll source: database user (the password is a ${secret:NAME})"),
                        "mode", Map.of("type", "string", "enum", List.of("read", "write"), "description", "sql: read (default, one SELECT) or write"),
                        "maxRows", Map.of("type", List.of("integer", "string"), "description", "sql: most rows returned (default 1000, max 10000); jdbc poll source: most rows per poll (max 100)"),
                        "queryTimeoutSeconds", Map.of("type", List.of("integer", "string"), "description", "sql, jdbc poll source: query time limit (default 30, max 300)"),
                        "cursorColumn", Map.of("type", "string", "description", "jdbc poll source: result column that only grows (an id or timestamp)"),
                        "initialCursor", Map.of("type", List.of("string", "integer"), "description", "jdbc poll source: where to start, so a whole table is never replayed"),
                        "path", Map.of("type", "string", "description", "fs-*, fs poll source: file or directory inside the endpoint directory"),
                        "glob", Map.of("type", "string", "description", "fs-list, fs poll source: file name pattern such as *.csv"),
                        "encoding", Map.of("type", "string", "description", "fs-read, fs-write: utf-8 (default) or base64"),
                        "overwrite", Map.of("type", "boolean", "description", "fs-write, fs-move: replace an existing file (default: refuse)"),
                        "settleSeconds", Map.of("type", List.of("integer", "string"), "description", "fs poll source: wait this long after a file's last change before handing it over (default 2)"),
                        "includeExisting", Map.of("type", List.of("boolean", "string"), "description", "fs poll source: also hand over files already there at the first poll"),
                        "urlPrefix", Map.of("type", "string", "description", "file-fetch: the address the configured headers may be sent to (the fetched url must stay under it)"),
                        "baseUrl", Map.of("type", "string", "description", "camel: http(s) URL of the Camel runtime that exposes the route"),
                        "route", Map.of("type", "string", "description", "camel: path of the route below baseUrl, for example orders/enrich"),
                        "headers", Map.of("type", "object", "description", "http, file-fetch: request headers; may use ${secret:NAME}"),
                        "query", Map.of("type", List.of("object", "string"), "description", "http: an object of query parameters; graphql: the query text, fixed in the definition (inputs are its variables)"),
                        "timeoutMs", Map.of("type", "integer", "minimum", 100, "maximum", 60000),
                        "maxResponseBytes", Map.of("type", "integer", "minimum", 1, "maximum", 10485760),
                        "operation", Map.of("type", "string", "description", "telegram: sendMessage|sendPhoto|sendVoice|downloadFile; slack: sendMessage|uploadFile; gmail: send; a2a: send|getTask|cancelTask|agentCard; mcp: callTool|listTools; openapi: a generated operation name (the operationId), or listOperations; github: createIssue|comment|getIssue|listIssues; notion: createPage|appendText|queryDatabase; gcal: list|create|delete; gsheets: read|append; airtable: createRecord|updateRecord|listRecords; twilio, resend: send; todoist: createTask|listTasks|closeTask; linear: createIssue|comment|listIssues; trello: createCard|listCards; soap: the WSDL operation name (mode: describe lists them)"),
                        "baseUrl", Map.of("type", "string", "description", "telegram/slack/whatsapp/gmail: API base URL override; approval-link: ${secret:APPROVAL_BASE_URL}, the release's public https URL"),
                        "botToken", Map.of("type", "string", "description", "telegram/slack: ${secret:NAME}"),
                        "accessToken", Map.of("type", "string", "description", "whatsapp/gmail/gcal/gsheets: ${secret:NAME} (Google: ${secret:oauth.CONNECTION})"),
                        "phoneNumberId", Map.of("type", "string", "description", "whatsapp: sender phone number id"),
                        "secret", Map.of("type", "string", "description", "approval-link: ${secret:APPROVAL_LINK_SECRET}, the key that signs the links (32 or more characters)"),
                        "ttlMinutes", Map.of("type", List.of("integer", "string"), "description", "approval-link: how long the links work (1 to 10080, default 1440)"),
                        "allowedRecipients", Map.of("type", "array", "items", Map.of("type", "string"), "description", "gmail: only these addresses may be emailed"),
                        "host", Map.of("type", "string", "description", "smtp: server host name"),
                        "port", Map.of("type", "integer", "minimum", 1, "maximum", 65535, "description", "smtp: server port (default 465 tls / 587 starttls)"),
                        "security", Map.of("type", "string", "enum", List.of("tls", "starttls", "none"), "description", "smtp: none is refused when credentials are set"),
                        "username", Map.of("type", "string", "description", "smtp: account name"),
                        "password", Map.of("type", "string", "description", "smtp: ${secret:NAME}"),
                        "from", Map.of("type", "string", "description", "smtp: sender address"),
                        "fromName", Map.of("type", "string", "description", "smtp: sender display name"),
                        "webhookUrl", Map.of("type", "string", "description", "discord/teams: ${secret:NAME} holding the webhook URL"),
                        "token", Map.of("type", "string", "description", "github/notion/airtable: ${secret:NAME}"),
                        "allowedRepos", Map.of("type", "array", "items", Map.of("type", "string"), "description", "github: required, owner/name or owner/*"),
                        "allowedDatabases", Map.of("type", "array", "items", Map.of("type", "string"), "description", "notion: database ids"),
                        "allowedPages", Map.of("type", "array", "items", Map.of("type", "string"), "description", "notion: page ids for appendText"),
                        "allowedCalendars", Map.of("type", "array", "items", Map.of("type", "string"), "description", "gcal: optional calendar ids"),
                        "accountSid", Map.of("type", "string", "description", "twilio: account SID (AC...)"),
                        "authToken", Map.of("type", "string", "description", "twilio: ${secret:NAME}"),
                        "apiKey", Map.of("type", "string", "description", "resend: ${secret:NAME}"),
                        "allowedTo", Map.of("type", "array", "items", Map.of("type", "string"), "description", "twilio: required, exact E.164 numbers"),
                        "allowedRecipients", Map.of("type", "array", "items", Map.of("type", "string"), "description", "resend: required, addresses or @domain"),
                        "allowedTables", Map.of("type", "array", "items", Map.of("type", "string"), "description", "airtable: required, appXXXX/Table or appXXXX/*"),
                        "allowedProjects", Map.of("type", "array", "items", Map.of("type", "string"), "description", "todoist: required project ids"),
                        "allowedTeams", Map.of("type", "array", "items", Map.of("type", "string"), "description", "linear: required team ids"),
                        "allowedLists", Map.of("type", "array", "items", Map.of("type", "string"), "description", "trello: required list ids"),
                        "wsdl", Map.of("type", "string", "description", "soap: WSDL URL, or the WSDL text itself"),
                        "allowedOperations", Map.of("type", "array", "items", Map.of("type", "string"), "description", "soap: required, exact operation names"),
                        "endpoint", Map.of("type", "string", "description", "soap: overrides the address in the WSDL"),
                        "wsSecurity", Map.of("type", "string", "enum", List.of("usernameToken"), "description", "soap: WS-Security UsernameToken using username/password"),
                        "passwordType", Map.of("type", "string", "enum", List.of("digest", "text"), "description", "soap wsSecurity: digest (default) or text"),
                        "allowedSpreadsheets", Map.of("type", "array", "items", Map.of("type", "string"), "description", "gsheets: required spreadsheet ids"),
                        "notifyAttendees", Map.of("type", "boolean", "description", "gcal: email attendees (default false)"),
                        "tool", Map.of("type", "string", "description", "mcp: tool name on the server"),
                        "spec", Map.of("type", "string", "description", "openapi: the Swagger 2.0 / OpenAPI 3.x document text (JSON or YAML); give this or specUrl", "maxLength", 5_000_000),
                        "specUrl", Map.of("type", "string", "description", "openapi: URL of the document (fetched with the URL guard, cached a minute); give this or spec"),
                        "methods", Map.of("type", "array", "items", Map.of("type", "string", "enum", List.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE")),
                                "description", "openapi: HTTP methods that may be called (default GET and HEAD; name POST/PUT/PATCH/DELETE to allow changes)"),
                        "includeTags", Map.of("type", "array", "items", Map.of("type", "string"), "description", "openapi: only operations with one of these tags"),
                        "excludeTags", Map.of("type", "array", "items", Map.of("type", "string"), "description", "openapi: skip operations with one of these tags"),
                        "includePaths", Map.of("type", "array", "items", Map.of("type", "string"), "description", "openapi: only these path patterns"),
                        "excludePaths", Map.of("type", "array", "items", Map.of("type", "string"), "description", "openapi: skip these path patterns"),
                        "failOnError", Map.of("type", "boolean", "description", "openapi: fail the node when the API answers with an error (default true)"),
                        "outputMap", Map.of("type", "object", "description", "mcp: variable name to path in {result,text,isError,content}"),
                        "knowledge", Map.of("type", "string", "description", "rag-ingest, rag-search, rag-forget, rag-list: name of the knowledge base (kept per tenant)"),
                        "graphCollection", Map.of("type", "string", "minLength", 1, "maxLength", 200, "description", "graph-query, graph-retract and graph-ingest: tenant-scoped graph collection id"),
                        "graphDirection", Map.of("type", "string", "enum", List.of("OUTGOING", "INCOMING", "BOTH"), "description", "graph-query: relationship traversal direction (default BOTH)"),
                        "graphMaxDepth", Map.of("type", "integer", "minimum", 1, "maximum", 3, "description", "graph-query: maximum traversal depth (default 2)"),
                        "graphMaxNodes", Map.of("type", "integer", "minimum", 1, "maximum", 1000, "description", "graph-query: maximum returned entities (default 100)"),
                        "graphMaxEdges", Map.of("type", "integer", "minimum", 1, "maximum", 2000, "description", "graph-query: maximum returned relationships (default 200)"),
                        "extractorId", Map.of("type", "string", "maxLength", 200, "description", "graph-ingest: provenance label for the configured extraction provider"),
                        "chunking", Map.of("type", "object", "description", "rag-ingest: how documents are cut (type: fixed, paragraph, heading, clause or parent-child, plus size settings)"),
                        "embedder", Map.of("type", List.of("string", "object"), "description", "rag-ingest: none (keyword search only), {type: hashing, dimensions} or {type: openai, model, dimensions, baseUrl, apiKey: ${secret:NAME}}"),
                        "retrieval", Map.of("type", "object", "description", "rag-search: method (bm25, vector, hybrid), topK, mmr, filters"),
                        "maxDocuments", Map.of("type", "integer", "minimum", 1, "description", "rag-ingest: documents allowed in the base"),
                        "maxChunks", Map.of("type", "integer", "minimum", 1, "description", "rag-ingest: chunks allowed in the base"),
                        "ttlDays", Map.of("type", List.of("integer", "string"), "description", "rag-ingest: default life in days (1-3650) of the documents it adds; a document's own ttlDays wins"),
                        "persist", Map.of("type", "boolean", "description", "rag-ingest: false keeps the base in memory only (default: saved when file storage is configured)"),
                        "inputMapping", Map.of("type", "object", "description", "Mapper spec producing the connector inputs (overrides 'inputs')"),
                        "outputMapping", Map.of("type", "object", "description", "Mapper spec over {process variables, result} producing the node outputs"),
                        "outputMode", Map.of("type", "string", "enum", java.util.List.of("replace", "merge")),
                        "omitNull", Map.of("type", "boolean"),
                        "failOnToolError", Map.of("type", "boolean", "description", "mcp: fail the node when the tool reports isError (default true)"),
                        "allowDynamicQuery", Map.of("type", "boolean", "description", "graphql: let the inputs supply the query (off by default; leave it off for a tool a model may call)"),
                        "operationName", Map.of("type", "string", "description", "graphql: which operation of the query document to run"),
                        "failOnErrors", Map.of("type", "boolean", "description", "graphql: fail the node when the answer has errors (default true)"),
                        "cardUrl", Map.of("type", "string", "description", "a2a agentCard: where the agent card is (default <origin>/.well-known/agent-card.json)"),
                        "blocking", Map.of("type", "boolean", "description", "a2a: ask the agent to answer when done (default true)"),
                        "failOnTaskFailure", Map.of("type", "boolean", "description", "a2a: fail the node when the task failed, was rejected or canceled (default true)"),
                        "service", Map.of("type", "string", "description", "grpc (Connect protocol, JSON only): the service name, e.g. acme.v1.Orders"),
                        "subprotocol", Map.of("type", "string", "description", "websocket: Sec-WebSocket-Protocol to request"),
                        "collect", Map.of("type", "integer", "minimum", 0, "maximum", 20, "description", "websocket: how many messages to wait for (0 = send only)"),
                        "waitMs", Map.of("type", "integer", "minimum", 100, "maximum", 60000, "description", "websocket: how long to wait for them"),
                        "maxBytes", Map.of("type", "integer", "minimum", 1024, "maximum", 10485760, "description", "websocket: total size of the answers"),
                        "language", Map.of("type", "string", "description", "script: ces (default), javascript or python (the last two only when the operator enabled them; not a sandbox). transcribe: ISO 639-1 code such as id or en"),
                        "code", Map.of("type", "string", "description", "script: the code, fixed in the definition; inputs are bound as 'input'"),
                        "engine", Map.of("type", "string", "description", "script (javascript/python): the JSR-223 engine name to use"),
                        "model", Map.of("type", "string", "description", "transcribe (default whisper-1), speak (default tts-1), describe (default gpt-4o-mini), image-generate: the model name"),
                        "voice", Map.of("type", "string", "description", "speak: the voice name (default alloy)"),
                        "format", Map.of("type", "string", "enum", List.of("opus", "mp3", "wav"), "description", "speak: audio format (opus shows as a voice note in Telegram)")), true)));
        l.add(new Entry("BUSINESS_RULE_TASK", "Business rule (DMN)", "Tasks", "Evaluates a published decision", false, Integer.MAX_VALUE, 1,
                obj(List.of("model"), Map.of(
                        "model", Map.of("type", "string", "minLength", 1, "description", "Id of a published DECISION"),
                        "inputs", Map.of("type", "object", "description", "Input name to expression; default is all variables"),
                        "decisions", Map.of("type", "array", "items", Map.of("type", "string"))), false)));
        l.add(new Entry("AGENT_TASK", "AI agent", "Tasks", "Runs an agent by id or an inline spec", false, Integer.MAX_VALUE, 1,
                obj(List.of("agent"), Map.of("agent", Map.of("type", List.of("string", "object"),
                        "description", "Id of a published AGENT, or an inline agent spec"),
                        "forget", Map.of("type", "boolean", "description", "Instead of asking the model, forget this conversation (the agent's memory for the key of this message)")), true)));
        l.add(new Entry("EIP_TASK", "Integration pipeline (EIP)", "Tasks", "Runs an inline message pipeline", false, Integer.MAX_VALUE, 1,
                obj(List.of("pipeline"), Map.of("pipeline", Map.of("type", "object"), "message", EXPRESSION), true)));
        l.add(new Entry("USER_TASK", "Human task", "Tasks", "Creates a task for a person and waits", true, Integer.MAX_VALUE, 1,
                obj(List.of(), Map.of("title", Map.of("type", "string"), "assignee", Map.of("type", "string"),
                        "form", Map.of("type", "object", "description", "Opaque form definition for the UI")), false)));
        l.add(new Entry("TIMER_EVENT", "Timer", "Events", "Waits for a duration or until a moment", true, Integer.MAX_VALUE, 1,
                obj(List.of(), Map.of("duration", DURATION,
                        "until", Map.of("type", "string", "description", "ISO-8601 date-time, e.g. 2026-12-31T09:00:00Z")), false)));
        l.add(new Entry("MESSAGE_CATCH_EVENT", "Wait for message", "Events", "Waits for a correlated message", true, Integer.MAX_VALUE, 1,
                obj(List.of("message"), Map.of("message", Map.of("type", "string", "minLength", 1),
                        "correlation", EXPRESSION), false)));
        return List.copyOf(l);
    }
}
