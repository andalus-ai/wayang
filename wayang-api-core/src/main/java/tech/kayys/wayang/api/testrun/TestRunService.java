package tech.kayys.wayang.api.testrun;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.RateLimiter;
import tech.kayys.wayang.api.WayangApi;
import tech.kayys.wayang.api.definition.DefinitionKind;
import tech.kayys.wayang.api.definition.StoredDefinition;
import tech.kayys.wayang.api.definition.Studio;
import tech.kayys.wayang.api.project.WorkspaceBundle;
import tech.kayys.wayang.api.project.WorkspaceService;
import tech.kayys.wayang.embed.DryRun;
import tech.kayys.wayang.embed.ReleaseBundle;
import tech.kayys.wayang.runtime.json.Json;

/**
 * A test run of a process <em>draft</em>: the draft and the other definitions of its project (their drafts where there are some)
 * are bundled in memory and run by {@link DryRun}, which reaches only mocks. Nothing is stored, no run is created, no secret or
 * setting is read. The caller needs only what reading those definitions needs; the same visibility rules as export apply, and the
 * same refusal when a definition holds a credential written out in full. See {@code docs/architecture/DRY-RUN.md}.
 */
public final class TestRunService {

    static final int MAX_ENTRIES = 100;
    static final int MAX_INPUT_CHARS = 200_000;

    private final WayangApi api;
    private final WorkspaceService workspace;
    private final RateLimiter limiter; // nullable

    public TestRunService(WayangApi api, WorkspaceService workspace, RateLimiter limiter) {
        this.api = api;
        this.workspace = workspace;
        this.limiter = limiter;
    }

    /**
     * @param request {@code input} (object), {@code connectors} (name to the canned response object), {@code autoMock} (default true),
     *                {@code agents} (agent id to reply text), {@code defaultAgentReply}, {@code waits} (node id to outputs object)
     * @return {@link DryRun.Result#toMap()} plus {@code notes}
     */
    public Map<String, Object> run(Principal p, String processId, Map<String, Object> request) {
        Request r = begin(p, request);
        StoredDefinition draft = api.getDraft(p, DefinitionKind.PROCESS, processId);
        String projectId = Studio.projectId(draft.document());
        Map<String, Object> bundle = projectId != null ? workspace.export(p, projectId, false, false) : single("PROCESS", processId, draft);
        List<String> notes = new ArrayList<>();
        notes.add(projectId != null ? "Ran the drafts of this project, and the published version of definitions that have no draft."
                : "This process is in no project, so only it was bundled: anything it refers to is missing.");
        return execute(bundle, processId, r.input(), r.options(), notes);
    }

    /**
     * A test run of one pipeline draft: a message in, the messages out of every top-level step, with the connectors the pipeline calls
     * mocked. The pipeline runs as the only node of a throw-away process; {@code request.message} (any JSON, default an empty object)
     * is the message body. Each step's messages are in the {@code trace} output of node {@code eip}.
     */
    public Map<String, Object> runPipeline(Principal p, String pipelineId, Map<String, Object> request) {
        Request r = begin(p, request);
        StoredDefinition draft = api.getDraft(p, DefinitionKind.PIPELINE, pipelineId);
        Object message = request == null ? null : request.get("message");
        if (message != null && Json.write(message).length() > MAX_INPUT_CHARS) {
            throw ApiException.badRequest("message is too large for a test run");
        }
        Map<String, Object> pipeline = new LinkedHashMap<>(draft.document());
        pipeline.remove("studio");
        Map<String, Object> eip = new LinkedHashMap<>();
        eip.put("pipeline", pipeline);
        eip.put("message", "input");
        Map<String, Object> bundle = single("PROCESS", WRAPPER, wrapper("EIP_TASK", eip));
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("input", message == null ? Map.of() : message);
        return execute(bundle, WRAPPER, input, r.options(),
                List.of("The pipeline ran as the only node (eip) of a throw-away process; the messages after each step are in its trace."));
    }

    /**
     * A test run of one agent draft: what the agent would be asked, with the model replaced by a canned reply. The agent runs as the only
     * node of a throw-away process, in the bundle of its project so that its skills resolve. {@code request.input} are the variables its
     * input template can read. No model and no tool is called: the recorded call shows the rendered system prompt and prompt.
     */
    public Map<String, Object> runAgent(Principal p, String agentId, Map<String, Object> request) {
        Request r = begin(p, request);
        StoredDefinition draft = api.getDraft(p, DefinitionKind.AGENT, agentId);
        String projectId = Studio.projectId(draft.document());
        Map<String, Object> bundle = projectId != null ? workspace.export(p, projectId, false, false) : single("AGENT", agentId, draft);
        addWrapper(bundle, wrapper("AGENT_TASK", Map.of("agent", agentId)));
        List<String> notes = List.of("The agent ran as the only node (agent) of a throw-away process with its model mocked; tools are listed, not called.");
        return execute(bundle, WRAPPER, r.input(), r.options(), notes);
    }

    private record Request(DryRun.Options options, Map<String, Object> input) {
    }

    private Request begin(Principal p, Map<String, Object> request) {
        if (limiter != null) {
            limiter.check(p);
        }
        Map<String, Object> req = request == null ? Map.of() : request;
        DryRun.Options options = options(req);
        Map<String, Object> input = object(req.get("input"), "input");
        if (Json.write(input).length() > MAX_INPUT_CHARS) {
            throw ApiException.badRequest("input is too large for a test run");
        }
        return new Request(options, input);
    }

    private Map<String, Object> execute(Map<String, Object> bundle, String processId, Map<String, Object> input, DryRun.Options options,
            List<String> notes) {
        List<String> leaks = new ArrayList<>(WorkspaceBundle.literalCredentials("definitions", bundle.get("definitions")));
        if (!leaks.isEmpty()) {
            throw new ApiException(ApiException.Code.VALIDATION_FAILED,
                    "Not run: these look like credentials written out in full. Store them as secrets and use ${secret:NAME}", leaks);
        }
        releasable(bundle);
        ReleaseBundle parsed;
        try {
            parsed = ReleaseBundle.parse(Json.write(bundle));
        } catch (IllegalArgumentException e) {
            throw new ApiException(ApiException.Code.VALIDATION_FAILED, "Cannot test run: " + e.getMessage());
        }
        DryRun.Result result;
        try {
            result = DryRun.run(parsed, processId, input, options);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new ApiException(ApiException.Code.VALIDATION_FAILED, "Cannot test run: " + e.getMessage());
        }
        Map<String, Object> out = new LinkedHashMap<>(result.toMap());
        out.put("notes", notes);
        return out;
    }

    // ------------------------------------------------------------------ internals

    /** A draft has publishedVersion 0, which a bundle refuses; a test run does not publish, so it is given 1 and the hash is redone. */
    @SuppressWarnings("unchecked")
    private static void releasable(Map<String, Object> bundle) {
        for (Object o : (List<Object>) bundle.get("definitions")) {
            Map<String, Object> d = (Map<String, Object>) o;
            Object v = d.get("publishedVersion");
            if (!(v instanceof Number n) || n.intValue() < 1) {
                d.put("publishedVersion", 1);
            }
        }
        Map<String, Object> integrity = new LinkedHashMap<>();
        integrity.put("sha256", WorkspaceBundle.sha256(bundle));
        bundle.put("integrity", integrity);
    }

    private static Map<String, Object> single(String kind, String id, StoredDefinition draft) {
        return single(kind, id, new LinkedHashMap<>(draft.document()));
    }

    private static Map<String, Object> single(String kind, String id, Map<String, Object> document) {
        Map<String, Object> bundle = new LinkedHashMap<>();
        bundle.put("format", WorkspaceBundle.FORMAT);
        bundle.put("formatVersion", WorkspaceBundle.VERSION);
        bundle.put("project", Map.of("name", id));
        Map<String, Object> def = new LinkedHashMap<>();
        def.put("kind", kind);
        def.put("id", id);
        def.put("publishedVersion", 1);
        def.put("document", document);
        bundle.put("definitions", new ArrayList<>(List.of(def)));
        bundle.put("triggers", List.of());
        bundle.put("config", Map.of("project", Map.of(), "tenant", Map.of()));
        bundle.put("requires", Map.of("secrets", List.of(), "externalSecrets", List.of(), "oauthConnections", List.of(), "config", List.of()));
        return bundle;
    }

    /** Id of the throw-away process that wraps a pipeline or an agent. */
    static final String WRAPPER = "wayang-test-run";

    /** start -> one node (id {@code eip} or {@code agent}) -> end. */
    private static Map<String, Object> wrapper(String type, Map<String, Object> config) {
        String node = "EIP_TASK".equals(type) ? "eip" : "agent";
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("id", WRAPPER);
        doc.put("name", "Test run");
        doc.put("elements", List.of(Map.of("id", "start", "type", "START_EVENT"), Map.of("id", node, "type", type, "config", config),
                Map.of("id", "end", "type", "END_EVENT")));
        doc.put("flows", List.of(Map.of("id", "f1", "source", "start", "target", node), Map.of("id", "f2", "source", node, "target", "end")));
        return doc;
    }

    @SuppressWarnings("unchecked")
    private static void addWrapper(Map<String, Object> bundle, Map<String, Object> process) {
        Map<String, Object> def = new LinkedHashMap<>();
        def.put("kind", "PROCESS");
        def.put("id", WRAPPER);
        def.put("publishedVersion", 1);
        def.put("document", process);
        ((List<Object>) bundle.get("definitions")).add(def);
    }

    private static DryRun.Options options(Map<String, Object> req) {
        Map<String, Map<String, Object>> connectors = new LinkedHashMap<>();
        Map<String, Object> rawConnectors = object(req.get("connectors"), "connectors");
        for (Map.Entry<String, Object> e : rawConnectors.entrySet()) {
            connectors.put(e.getKey(), object(e.getValue(), "connectors." + e.getKey()));
        }
        Map<String, String> agents = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : object(req.get("agents"), "agents").entrySet()) {
            if (!(e.getValue() instanceof String s)) {
                throw ApiException.badRequest("agents." + e.getKey() + " must be a text");
            }
            agents.put(e.getKey(), s);
        }
        Map<String, Map<String, Object>> waits = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : object(req.get("waits"), "waits").entrySet()) {
            waits.put(e.getKey(), object(e.getValue(), "waits." + e.getKey()));
        }
        Object auto = req.get("autoMock");
        if (auto != null && !(auto instanceof Boolean)) {
            throw ApiException.badRequest("autoMock must be true or false");
        }
        Object reply = req.get("defaultAgentReply");
        if (reply != null && !(reply instanceof String)) {
            throw ApiException.badRequest("defaultAgentReply must be a text");
        }
        return new DryRun.Options(connectors, auto == null || (Boolean) auto, agents, (String) reply, waits, null);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(Object v, String name) {
        if (v == null) {
            return Map.of();
        }
        if (!(v instanceof Map<?, ?> m)) {
            throw ApiException.badRequest(name + " must be an object");
        }
        if (m.size() > MAX_ENTRIES) {
            throw ApiException.badRequest(name + " holds more than " + MAX_ENTRIES + " entries");
        }
        for (Object k : m.keySet()) {
            if (!(k instanceof String)) {
                throw ApiException.badRequest(name + " has a key that is not a text");
            }
        }
        return (Map<String, Object>) m;
    }
}
