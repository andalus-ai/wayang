package tech.kayys.wayang.api;

import tech.kayys.wayang.api.definition.AutoLayout;
import tech.kayys.wayang.api.definition.DefinitionKind;
import tech.kayys.wayang.api.definition.DefinitionStore;
import tech.kayys.wayang.api.run.EventBus;
import tech.kayys.wayang.api.definition.NodeCatalog;
import tech.kayys.wayang.api.project.Project;
import tech.kayys.wayang.api.project.ProjectStore;
import tech.kayys.wayang.api.run.ReferenceRunEngine;
import tech.kayys.wayang.api.run.RunEngine;
import tech.kayys.wayang.api.run.RunEvent;
import tech.kayys.wayang.api.run.RunView;
import tech.kayys.wayang.api.definition.StoredDefinition;
import tech.kayys.wayang.api.definition.Studio;
import tech.kayys.wayang.api.run.TaskView;
import tech.kayys.wayang.api.definition.ValidationReport;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import tech.kayys.wayang.agent.AgentSpec;
import tech.kayys.wayang.agent.AgentSpecLoader;
import tech.kayys.wayang.agent.AgentPackageDependencyDeclaration;
import tech.kayys.wayang.bpmn.ElementType;
import tech.kayys.wayang.bpmn.ExecutionPlan;
import tech.kayys.wayang.bpmn.Issue;
import tech.kayys.wayang.bpmn.ProcessCompiler;
import tech.kayys.wayang.bpmn.ProcessMaps;
import tech.kayys.wayang.bpmn.ProcessModel;
import tech.kayys.wayang.bpmn.xml.BpmnXml;
import tech.kayys.wayang.dmn.DmnLoader;
import tech.kayys.wayang.eip.EipLoader;
import tech.kayys.wayang.eip.IdempotencyStore;
import tech.kayys.wayang.expression.Expressions;
import tech.kayys.wayang.runtime.WaitRegistry;
import tech.kayys.wayang.runtime.ComponentRegistry;
import tech.kayys.wayang.runtime.ComponentDescriptor;
import tech.kayys.wayang.runtime.ComponentIdentity;
import tech.kayys.wayang.runtime.ComponentRequirements;
import tech.kayys.wayang.runtime.Extensions;
import tech.kayys.wayang.runtime.json.Json;

/**
 * Transport-neutral application service behind REST, WebSocket and gRPC.
 * Every method takes the authenticated {@link Principal}, checks its
 * permission, and scopes data to the principal's tenant. Transports only
 * translate; they never decide.
 */
public final class WayangApi {

    public static final int MAX_DOCUMENT_CHARS = 2_000_000;
    public static final int MAX_LIST = 500;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_.-]{1,100}");

    private final DefinitionStore store;
    private final ProjectStore projects;
    private final RunEngine engine;
    private final WaitRegistry waits;
    private final EventBus bus;
    private final Clock clock;
    private final tech.kayys.wayang.api.definition.DefinitionTypeRegistry definitionTypes;
    private final AgentToolBindingPublicationCheck agentToolBindingPublicationCheck;

    private volatile tech.kayys.wayang.runtime.Profile profile = tech.kayys.wayang.runtime.Profile.fromEnvironment();
    private volatile ComponentRegistry componentRegistry;
    private volatile Mode mode = Mode.fromEnvironment();

    /** Design-only servers refuse to execute (see {@link Mode}). */
    public WayangApi withMode(Mode mode) {
        this.mode = java.util.Objects.requireNonNull(mode);
        return this;
    }

    public Mode mode() {
        return mode;
    }

    /** Trusted server-side definition descriptor lookup; imported bundle metadata is never used to register types. */
    public Optional<tech.kayys.wayang.api.definition.DefinitionTypeDescriptor> definitionType(String apiVersion) {
        return definitionTypes.find(apiVersion);
    }

    public Optional<tech.kayys.wayang.api.definition.DefinitionTypeDescriptor> definitionType(DefinitionKind legacyKind) {
        return definitionTypes.find(legacyKind);
    }

    public List<tech.kayys.wayang.api.definition.DefinitionTypeDescriptor> definitionTypes() {
        return definitionTypes.descriptors();
    }


    private void requireExecution() {
        if (!mode.executes()) {
            throw new ApiException(ApiException.Code.CONFLICT,
                    "this server runs in design mode: runs are executed by generated runtimes, not here");
        }
    }

    /** Which features this deployment serves: hides the rest from the palette and refuses to save them. */
    public WayangApi withProfile(tech.kayys.wayang.runtime.Profile profile) {
        this.profile = profile;
        this.componentRegistry = null;
        return this;
    }

    public tech.kayys.wayang.runtime.Profile profile() {
        return profile;
    }

    private ComponentRegistry componentRegistry() {
        ComponentRegistry current = componentRegistry;
        if (current == null) {
            synchronized (this) {
                current = componentRegistry;
                if (current == null) {
                    current = ComponentRegistry.standard(profile, Extensions.load(profile));
                    componentRegistry = current;
                }
            }
        }
        return current;
    }

    public WayangApi(DefinitionStore store, RunEngine engine, WaitRegistry waits, EventBus bus, Clock clock) {
        this(store, new ProjectStore.InMemory(), engine, waits, bus, clock);
    }

    public WayangApi(DefinitionStore store, ProjectStore projects, RunEngine engine, WaitRegistry waits, EventBus bus,
            Clock clock) {
        this(store, projects, engine, waits, bus, clock,
                tech.kayys.wayang.api.definition.DefinitionTypeRegistry.load());
    }

    /** Explicit registry injection for embedded deployments and deterministic extension tests. */
    public WayangApi(DefinitionStore store, ProjectStore projects, RunEngine engine, WaitRegistry waits, EventBus bus,
            Clock clock, tech.kayys.wayang.api.definition.DefinitionTypeRegistry definitionTypes) {
        this(store, projects, engine, waits, bus, clock, definitionTypes,
                AgentToolBindingPublicationCheck.unconfigured());
    }

    /** Full application wiring, including the live agent tool-binding publication check. */
    public WayangApi(DefinitionStore store, ProjectStore projects, RunEngine engine, WaitRegistry waits, EventBus bus,
            Clock clock, tech.kayys.wayang.api.definition.DefinitionTypeRegistry definitionTypes,
            AgentToolBindingPublicationCheck agentToolBindingPublicationCheck) {
        this.store = store;
        this.projects = projects;
        this.engine = engine;
        this.waits = waits;
        this.bus = bus;
        this.clock = clock;
        this.definitionTypes = java.util.Objects.requireNonNull(definitionTypes, "definitionTypes");
        this.agentToolBindingPublicationCheck = java.util.Objects.requireNonNull(
                agentToolBindingPublicationCheck, "agentToolBindingPublicationCheck");
    }

    // ------------------------------------------------------------- definitions

    /** Registered extension definition types; built-in legacy kinds remain on the enum API. */
    public List<tech.kayys.wayang.api.definition.DefinitionTypeDescriptor> extensionDefinitionTypes() {
        return definitionTypes.descriptors().stream().filter(d -> d.legacyKind() == null).toList();
    }

    /** Validate an extension document during workspace dry-run without persisting it. */
    public List<String> validateTypedDocument(Principal p, String apiVersion, String id, Map<String, Object> doc) {
        requireAnywhere(p, Permission.DEFINITION_WRITE);
        var descriptor = definitionTypes.find(apiVersion)
                .filter(d -> d.legacyKind() == null)
                .orElseThrow(() -> ApiException.badRequest("Unknown extension definition apiVersion '" + apiVersion + "'"));
        if (doc == null) throw ApiException.badRequest("Missing document");
        checkId(id);
        Object documentId = doc.get("id");
        if (documentId != null && !id.equals(String.valueOf(documentId))) {
            throw ApiException.badRequest("Document id '" + documentId + "' does not match path id '" + id + "'");
        }
        Map<String, Object> copy = new LinkedHashMap<>(doc);
        copy.put("id", id);
        checkSize(copy);
        Studio.check(copy);
        validateAgentPackageDependencies(copy);
        String projectId = Studio.projectId(copy);
        requireIn(p, Permission.DEFINITION_WRITE, projectId);
        if (projectId != null && projects.get(p.tenantId(), projectId).isEmpty()) {
            throw ApiException.badRequest("Unknown project '" + projectId + "'");
        }
        return descriptor.validate(Studio.executable(copy));
    }

    public StoredDefinition saveTypedDraft(Principal p, String apiVersion, String id, Map<String, Object> doc,
            Long expectedRevision) {
        requireAnywhere(p, Permission.DEFINITION_WRITE);
        checkId(id);
        var descriptor = definitionTypes.find(apiVersion)
                .orElseThrow(() -> ApiException.badRequest("Unknown definition apiVersion '" + apiVersion + "'"));
        if (descriptor.legacyKind() != null) {
            return saveDraft(p, descriptor.legacyKind(), id, doc, expectedRevision);
        }
        if (doc == null) throw ApiException.badRequest("Missing document");
        Object docId = doc.get("id");
        if (docId != null && !id.equals(String.valueOf(docId))) {
            throw ApiException.badRequest("Document id '" + docId + "' does not match path id '" + id + "'");
        }
        checkSize(doc);
        Studio.check(doc);
        validateAgentPackageDependencies(doc);
        Map<String, Object> copy = new LinkedHashMap<>(doc);
        copy.put("id", id);
        List<String> schemaErrors = descriptor.validate(Studio.executable(copy));
        if (!schemaErrors.isEmpty()) throw ApiException.badRequest("Definition does not match " + apiVersion + ": " + String.join("; ", schemaErrors));
        String projectId = Studio.projectId(copy);
        requireIn(p, Permission.DEFINITION_WRITE, projectId);
        StoredDefinition existing = store.getDraft(p.tenantId(), apiVersion, id)
                .or(() -> store.getLatest(p.tenantId(), apiVersion, id)).orElse(null);
        if (existing != null && !java.util.Objects.equals(Studio.projectId(existing.document()), projectId)) {
            requireIn(p, Permission.DEFINITION_WRITE, Studio.projectId(existing.document()));
        }
        if (projectId != null && projects.get(p.tenantId(), projectId).isEmpty()) {
            throw ApiException.badRequest("Unknown project '" + projectId + "'");
        }
        return store.putDraft(p.tenantId(), apiVersion, id, copy, expectedRevision, p.userId(), clock.instant());
    }

    public StoredDefinition getTypedDraft(Principal p, String apiVersion, String id) {
        requireAnywhere(p, Permission.DEFINITION_READ);
        requireRegisteredType(apiVersion);
        StoredDefinition d = store.getDraft(p.tenantId(), apiVersion, id)
                .orElseThrow(() -> ApiException.notFound(apiVersion + " draft '" + id + "'"));
        return visible(p, Permission.DEFINITION_READ, d, () -> ApiException.notFound(apiVersion + " draft '" + id + "'"));
    }

    public StoredDefinition getTypedVersion(Principal p, String apiVersion, String id, Integer version) {
        requireAnywhere(p, Permission.DEFINITION_READ);
        requireRegisteredType(apiVersion);
        Optional<StoredDefinition> found = version == null ? store.getLatest(p.tenantId(), apiVersion, id)
                : store.getVersion(p.tenantId(), apiVersion, id, version);
        StoredDefinition d = found.orElseThrow(() -> ApiException.notFound(apiVersion + " '" + id + "'"));
        return visible(p, Permission.DEFINITION_READ, d, () -> ApiException.notFound(apiVersion + " '" + id + "'"));
    }

    public List<DefinitionSummary> listTyped(Principal p, String apiVersion, String projectId) {
        requireAnywhere(p, Permission.DEFINITION_READ);
        requireRegisteredType(apiVersion);
        List<DefinitionSummary> all = store.list(p.tenantId(), apiVersion);
        if (!p.can(Permission.DEFINITION_READ)) {
            all = all.stream().filter(d -> d.projectId() != null && p.can(Permission.DEFINITION_READ, d.projectId())).toList();
        }
        return projectId == null || projectId.isBlank() ? all
                : all.stream().filter(d -> projectId.equals(d.projectId())).toList();
    }

    public boolean deleteTypedDraft(Principal p, String apiVersion, String id) {
        requireAnywhere(p, Permission.DEFINITION_WRITE);
        requireRegisteredType(apiVersion);
        StoredDefinition d = store.getDraft(p.tenantId(), apiVersion, id).orElse(null);
        if (d != null) visible(p, Permission.DEFINITION_WRITE, d,
                () -> ApiException.notFound(apiVersion + " draft '" + id + "'"));
        return store.deleteDraft(p.tenantId(), apiVersion, id);
    }

    public StoredDefinition publishTyped(Principal p, String apiVersion, String id) {
        requireAnywhere(p, Permission.DEFINITION_WRITE);
        var descriptor = requireRegisteredType(apiVersion);
        if (descriptor.legacyKind() != null) return publish(p, descriptor.legacyKind(), id);
        StoredDefinition draft = store.getDraft(p.tenantId(), apiVersion, id)
                .orElseThrow(() -> ApiException.notFound(apiVersion + " draft '" + id + "'"));
        visible(p, Permission.DEFINITION_WRITE, draft, () -> ApiException.notFound(apiVersion + " draft '" + id + "'"));
        List<String> errors = descriptor.validate(Studio.executable(draft.document()));
        if (!errors.isEmpty()) {
            throw new ApiException(ApiException.Code.VALIDATION_FAILED,
                    "Cannot publish: definition does not match " + apiVersion, errors);
        }
        return store.publish(p.tenantId(), apiVersion, id, p.userId(), clock.instant());
    }

    private tech.kayys.wayang.api.definition.DefinitionTypeDescriptor requireRegisteredType(String apiVersion) {
        return definitionTypes.find(apiVersion)
                .orElseThrow(() -> ApiException.badRequest("Unknown definition apiVersion '" + apiVersion + "'"));
    }

    public StoredDefinition saveDraft(Principal p, DefinitionKind kind, String id, Map<String, Object> doc,
            Long expectedRevision) {
        requireAnywhere(p, Permission.DEFINITION_WRITE);
        checkId(id);
        if (doc == null) {
            throw ApiException.badRequest("Missing document");
        }
        Object docId = doc.get("id");
        if (docId != null && !id.equals(String.valueOf(docId))) {
            throw ApiException.badRequest("Document id '" + docId + "' does not match path id '" + id + "'");
        }
        checkSize(doc);
        Studio.check(doc);
        validateAgentPackageDependencies(doc);
        String projectId = Studio.projectId(doc);
        requireIn(p, Permission.DEFINITION_WRITE, projectId);
        // Moving a definition out of a project needs write access there too.
        StoredDefinition existing = store.getDraft(p.tenantId(), kind, id).or(() -> store.getLatest(p.tenantId(), kind, id)).orElse(null);
        if (existing != null) {
            String from = Studio.projectId(existing.document());
            if (!java.util.Objects.equals(from, projectId)) {
                requireIn(p, Permission.DEFINITION_WRITE, from);
            }
        }
        if (projectId != null && projects.get(p.tenantId(), projectId).isEmpty()) {
            throw ApiException.badRequest("Unknown project '" + projectId + "'");
        }
        Map<String, Object> copy = new LinkedHashMap<>(doc);
        copy.put("id", id);
        return store.putDraft(p.tenantId(), kind, id, copy, expectedRevision, p.userId(), clock.instant());
    }

    public StoredDefinition getDraft(Principal p, DefinitionKind kind, String id) {
        requireAnywhere(p, Permission.DEFINITION_READ);
        StoredDefinition d = store.getDraft(p.tenantId(), kind, id)
                .orElseThrow(() -> ApiException.notFound(kind + " draft '" + id + "'"));
        return visible(p, Permission.DEFINITION_READ, d, () -> ApiException.notFound(kind + " draft '" + id + "'"));
    }

    public StoredDefinition getVersion(Principal p, DefinitionKind kind, String id, Integer version) {
        requireAnywhere(p, Permission.DEFINITION_READ);
        Optional<StoredDefinition> d = version == null ? store.getLatest(p.tenantId(), kind, id)
                : store.getVersion(p.tenantId(), kind, id, version);
        StoredDefinition found = d.orElseThrow(() -> ApiException.notFound(kind + " '" + id + "'" + (version == null ? "" : " v" + version)));
        return visible(p, Permission.DEFINITION_READ, found,
                () -> ApiException.notFound(kind + " '" + id + "'" + (version == null ? "" : " v" + version)));
    }

    public List<DefinitionSummary> list(Principal p, DefinitionKind kind) {
        return list(p, kind, null);
    }

    /** @param projectId only definitions of this project, or all when null */
    public List<DefinitionSummary> list(Principal p, DefinitionKind kind, String projectId) {
        requireAnywhere(p, Permission.DEFINITION_READ);
        List<DefinitionSummary> all = store.list(p.tenantId(), kind);
        if (!p.can(Permission.DEFINITION_READ)) {
            all = all.stream().filter(d -> d.projectId() != null && p.can(Permission.DEFINITION_READ, d.projectId())).toList();
        }
        if (projectId == null) {
            return all;
        }
        return all.stream().filter(d -> projectId.equals(d.projectId())).toList();
    }

    public boolean deleteDraft(Principal p, DefinitionKind kind, String id) {
        requireAnywhere(p, Permission.DEFINITION_WRITE);
        StoredDefinition d = store.getDraft(p.tenantId(), kind, id).orElse(null);
        if (d != null) {
            visible(p, Permission.DEFINITION_WRITE, d, () -> ApiException.notFound(kind + " draft '" + id + "'"));
        }
        return store.deleteDraft(p.tenantId(), kind, id);
    }

    public ValidationReport validate(Principal p, DefinitionKind kind, Map<String, Object> doc) {
        requireAnywhere(p, Permission.DEFINITION_READ);
        checkSize(doc);
        Studio.check(doc);
        validateAgentPackageDependencies(doc);
        return validateDoc(p.tenantId(), kind, doc, java.util.Set.of());
    }

    /** As {@link #validate(Principal, DefinitionKind, Map)}, where the skills named in {@code bundleSkills} count as present (an import brings them along). */
    public ValidationReport validate(Principal p, DefinitionKind kind, Map<String, Object> doc, java.util.Set<String> bundleSkills) {
        requireAnywhere(p, Permission.DEFINITION_READ);
        checkSize(doc);
        Studio.check(doc);
        validateAgentPackageDependencies(doc);
        return validateDoc(p.tenantId(), kind, doc, bundleSkills);
    }

    /** Validates the current draft (including references) and freezes it as the next immutable version. */
    public StoredDefinition publish(Principal p, DefinitionKind kind, String id) {
        requireAnywhere(p, Permission.DEFINITION_WRITE);
        StoredDefinition draft = store.getDraft(p.tenantId(), kind, id)
                .orElseThrow(() -> ApiException.notFound(kind + " draft '" + id + "'"));
        visible(p, Permission.DEFINITION_WRITE, draft, () -> ApiException.notFound(kind + " draft '" + id + "'"));
        validateAgentPackageDependencies(draft.document());
        ValidationReport r = validateDoc(p.tenantId(), kind, draft.document(), java.util.Set.of());
        if (!r.valid()) {
            List<String> details = new ArrayList<>();
            for (ValidationReport.Item i : r.items()) {
                details.add(i.severity() + (i.elementId() == null ? "" : " [" + i.elementId() + "]") + ": " + i.message());
            }
            throw new ApiException(ApiException.Code.VALIDATION_FAILED, "Cannot publish: definition is invalid", details);
        }
        if (kind == DefinitionKind.AGENT) {
            AgentSpec agent = AgentSpecLoader.fromMap(Studio.executable(draft.document()), skill ->
                    store.getLatest(p.tenantId(), DefinitionKind.SKILL, skill)
                            .map(stored -> Studio.executable(stored.document())).orElse(null));
            String projectId = Studio.projectId(draft.document());
            List<String> bindingErrors = agentToolBindingPublicationCheck.validate(p, projectId, agent);
            if (!bindingErrors.isEmpty()) {
                throw new ApiException(ApiException.Code.VALIDATION_FAILED,
                        "Cannot publish: agent tool operation/connection bindings are invalid", bindingErrors);
            }
        }
        return store.publish(p.tenantId(), kind, id, p.userId(), clock.instant());
    }

    /** The tenant's saved agents that load (one that does not is left out: it reports its own problems when it is validated). */
    private Map<String, AgentSpec> savedAgents(String tenant) {
        Map<String, AgentSpec> out = new java.util.LinkedHashMap<>();
        for (var summary : store.list(tenant, DefinitionKind.AGENT)) {
            store.getLatest(tenant, DefinitionKind.AGENT, summary.id()).ifPresent(d -> {
                try {
                    out.put(summary.id(), AgentSpecLoader.fromMap(Studio.executable(d.document()), skill ->
                            store.getLatest(tenant, DefinitionKind.SKILL, skill).map(k -> Studio.executable(k.document())).orElse(null)));
                } catch (RuntimeException e) {
                    // skipped on purpose
                }
            });
        }
        return out;
    }

    private ValidationReport validateDoc(String tenant, DefinitionKind kind, Map<String, Object> fullDoc, java.util.Set<String> bundleSkills) {
        Map<String, Object> doc = Studio.executable(fullDoc);
        List<ValidationReport.Item> items = new ArrayList<>();
        try {
            switch (kind) {
                case PROCESS -> {
                    ProcessModel m = ProcessMaps.fromMap(doc);
                    List<String> explicitComponentIds = new ArrayList<>();
                    for (var element : m.elements().values()) {
                        try {
                            ComponentIdentity identity = ComponentIdentity.fromConfiguration(element.config());
                            if (identity != null) explicitComponentIds.add(identity.id());
                        } catch (IllegalArgumentException ex) {
                            items.add(new ValidationReport.Item("ERROR", element.id(), "component binding: " + ex.getMessage()));
                        }
                    }
                    try {
                        ComponentRequirements.resolve(
                                m.elements().values().stream().map(e -> e.type()).toList(),
                                explicitComponentIds, componentRegistry());
                    } catch (ComponentRegistry.ComponentResolutionException e) {
                        items.add(new ValidationReport.Item("ERROR", null, "component requirements: " + e.getMessage()));
                    }
                    for (Issue i : m.validate()) {
                        items.add(new ValidationReport.Item(i.severity().name(), i.elementId(), i.message()));
                    }
                    for (var e : m.elements().values()) {
                        if (!profile.allows(e.type())) {
                            items.add(new ValidationReport.Item("ERROR", e.id(), e.type() + " is not available in the '" + profile + "' profile"));
                        }
                        for (String problem : NodeCatalog.validateConfig(e.type(), e.config())) {
                            items.add(new ValidationReport.Item("ERROR", e.id(), "config " + problem));
                        }
                        try {
                            ComponentIdentity identity = ComponentIdentity.fromConfiguration(e.config());
                            if (identity != null) {
                                ComponentDescriptor descriptor = componentRegistry().find(identity.id());
                                if (descriptor == null) {
                                    items.add(new ValidationReport.Item("ERROR", e.id(),
                                            "component '" + identity.id() + "' is not available in profile '" + profile.name() + "'"));
                                } else if (identity.version() != null && !descriptor.version().equals(identity.version())) {
                                    items.add(new ValidationReport.Item("ERROR", e.id(),
                                            "component version mismatch for '" + identity.id() + "': requested="
                                                    + identity.version() + ", available=" + descriptor.version()));
                                }
                            }
                        } catch (IllegalArgumentException ex) {
                            items.add(new ValidationReport.Item("ERROR", e.id(), "component binding: " + ex.getMessage()));
                        }
                    }
                    if (items.stream().noneMatch(i -> i.severity().equals("ERROR"))) {
                        ProcessCompiler.compile(m);
                        items.addAll(referenceItems(tenant, m));
                    }
                }
                case DECISION -> DmnLoader.load(doc);
                case AGENT -> {
                    AgentSpec spec = AgentSpecLoader.fromMap(doc, id -> {
                        var stored = store.getLatest(tenant, DefinitionKind.SKILL, id);
                        if (stored.isPresent()) {
                            return Studio.executable(stored.get().document());
                        }
                        // a skill that arrives in the same import is checked on its own; here a stand-in lets the agent be checked
                        return bundleSkills.contains(id) ? Map.<String, Object>of("id", id, "instructions", "-") : null;
                    });
                    items.addAll(tech.kayys.wayang.api.definition.AgentToolCheck.check(spec));
                    if (spec.tools().stream().anyMatch(tech.kayys.wayang.agent.SubAgentGraph::isAgentTool)) {
                        items.addAll(tech.kayys.wayang.api.definition.AgentCallsCheck.check(spec, savedAgents(tenant)));
                    }
                }
                case SKILL -> tech.kayys.wayang.agent.SkillExpander.check(doc);
                case PIPELINE -> EipLoader.build(doc, tech.kayys.wayang.eip.Services.scratch((n, c, i) -> {
                    throw new tech.kayys.wayang.eip.Invoker.Permanent("validation only");
                }));
            }
        } catch (ProcessCompiler.InvalidProcessException e) {
            for (Issue i : e.issues()) {
                items.add(new ValidationReport.Item(i.severity().name(), i.elementId(), i.message()));
            }
        } catch (RuntimeException e) {
            items.add(new ValidationReport.Item("ERROR", null, String.valueOf(e.getMessage())));
        }
        return ValidationReport.of(items);
    }

    /** Referenced decisions must be published; referenced agents too, when named by id. */
    private List<ValidationReport.Item> referenceItems(String tenant, ProcessModel m) {
        List<ValidationReport.Item> out = new ArrayList<>();
        for (var e : m.elements().values()) {
            Object cfg;
            if (e.type() == ElementType.BUSINESS_RULE_TASK) {
                cfg = e.config().get("model");
                if (cfg instanceof String s && store.getLatest(tenant, DefinitionKind.DECISION, s).isEmpty()) {
                    out.add(new ValidationReport.Item("ERROR", e.id(), "Decision '" + s + "' is not published"));
                }
            } else if (e.type() == ElementType.AGENT_TASK) {
                cfg = e.config().get("agent");
                if (cfg instanceof String s && store.getLatest(tenant, DefinitionKind.AGENT, s).isEmpty()) {
                    out.add(new ValidationReport.Item("ERROR", e.id(), "Agent '" + s + "' is not published"));
                }
            } else if (e.type() == ElementType.EIP_TASK) {
                // a collect that sweeps to a process starts it later: it has to exist (published) by then
                for (String target : tech.kayys.wayang.eip.CollectSweeper.sweepTargets(e.config())) {
                    if (!target.equals(m.id()) && store.getLatest(tenant, DefinitionKind.PROCESS, target).isEmpty()) {
                        out.add(new ValidationReport.Item("ERROR", e.id(), "Process '" + target + "' is not published"));
                    }
                }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- projects

    public Project createProject(Principal p, String name, String description) {
        require(p, Permission.DEFINITION_WRITE);
        checkName(name);
        return projects.create(p.tenantId(), java.util.UUID.randomUUID().toString(), name.trim(), trimDescription(description),
                p.userId(), clock.instant());
    }

    public Project getProject(Principal p, String id) {
        requireAnywhere(p, Permission.DEFINITION_READ);
        if (!p.can(Permission.DEFINITION_READ, id)) {
            throw ApiException.notFound("Project '" + id + "'");
        }
        return projects.get(p.tenantId(), id).orElseThrow(() -> ApiException.notFound("Project '" + id + "'"));
    }

    public List<Project> listProjects(Principal p) {
        requireAnywhere(p, Permission.DEFINITION_READ);
        return projects.list(p.tenantId()).stream().filter(x -> p.can(Permission.DEFINITION_READ, x.id())).toList();
    }

    public Project updateProject(Principal p, String id, String name, String description) {
        requireAnywhere(p, Permission.DEFINITION_WRITE);
        if (!p.can(Permission.DEFINITION_WRITE, id)) {
            throw ApiException.notFound("Project '" + id + "'");
        }
        checkName(name);
        return projects.update(p.tenantId(), id, name.trim(), trimDescription(description), clock.instant())
                .orElseThrow(() -> ApiException.notFound("Project '" + id + "'"));
    }

    /** Deletes the project only when no definition still refers to it. */
    public void deleteProject(Principal p, String id) {
        require(p, Permission.DEFINITION_WRITE);
        if (projects.get(p.tenantId(), id).isEmpty()) {
            throw ApiException.notFound("Project '" + id + "'");
        }
        for (var descriptor : definitionTypes.descriptors()) {
            if (store.list(p.tenantId(), descriptor.apiVersion()).stream().anyMatch(d -> id.equals(d.projectId()))) {
                throw new ApiException(ApiException.Code.CONFLICT, "Project '" + id + "' still contains "
                        + descriptor.kind().toLowerCase() + " definitions; move or delete them first");
            }
        }
        if (store.referencesProject(p.tenantId(), id)) {
            throw new ApiException(ApiException.Code.CONFLICT, "Project '" + id + "' is still referenced by one or more drafts or "
                    + "published definition versions; move or delete the drafts and remove retained published references first");
        }
        projects.delete(p.tenantId(), id);
    }

    private static void checkName(String name) {
        if (name == null || name.isBlank() || name.length() > 200) {
            throw ApiException.badRequest("Project name is required (max 200 characters)");
        }
    }

    private static String trimDescription(String d) {
        if (d != null && d.length() > 2000) {
            throw ApiException.badRequest("Description is longer than 2000 characters");
        }
        return d;
    }

    // -------------------------------------------------------------- BPMN XML

    /** Converts BPMN XML to the native document form for the Studio to edit; nothing is stored. */
    public Map<String, Object> importBpmn(Principal p, String xml) {
        requireAnywhere(p, Permission.DEFINITION_READ);
        if (xml == null || xml.length() > MAX_DOCUMENT_CHARS) {
            throw ApiException.badRequest("BPMN XML missing or larger than " + MAX_DOCUMENT_CHARS + " characters");
        }
        try {
            ProcessModel m = BpmnXml.parse(xml);
            return Studio.withLayout(ProcessMaps.toMap(m), AutoLayout.layered(m));
        } catch (RuntimeException e) {
            throw ApiException.badRequest("Cannot import BPMN: " + e.getMessage());
        }
    }

    public String exportBpmn(Principal p, String id, Integer version) {
        StoredDefinition d = version == null && store.getLatest(p.tenantId(), DefinitionKind.PROCESS, id).isEmpty()
                ? getDraft(p, DefinitionKind.PROCESS, id)
                : getVersion(p, DefinitionKind.PROCESS, id, version);
        try {
            return BpmnXml.write(ProcessMaps.fromMap(Studio.executable(d.document())));
        } catch (tech.kayys.wayang.bpmn.xml.BpmnXmlException | IllegalArgumentException e) {
            throw new ApiException(ApiException.Code.VALIDATION_FAILED, "Cannot export to BPMN: " + e.getMessage());
        }
    }

    // ---------------------------------------------------------- authoring aids

    /** The Studio palette with config schemas. */
    public List<Map<String, Object>> nodeCatalog(Principal p) {
        requireAnywhere(p, Permission.DEFINITION_READ);
        return NodeCatalog.entries().stream().filter(e -> profile.allows(tech.kayys.wayang.bpmn.ElementType.valueOf(e.type()))).map(NodeCatalog.Entry::toMap).toList();
    }

    public Object evalExpression(Principal p, String expression, Map<String, Object> variables) {
        requireAnywhere(p, Permission.DEFINITION_READ);
        if (expression == null || expression.length() > 10_000) {
            throw ApiException.badRequest("Expression missing or too long");
        }
        try {
            return Expressions.evaluate(expression, variables == null ? Map.of() : variables);
        } catch (RuntimeException e) {
            throw ApiException.badRequest(e.getMessage());
        }
    }

    public Map<String, Object> testDecision(Principal p, Map<String, Object> doc, Map<String, Object> inputs) {
        requireAnywhere(p, Permission.DEFINITION_READ);
        checkSize(doc);
        try {
            return DmnLoader.load(doc).evaluate(inputs == null ? Map.of() : inputs);
        } catch (RuntimeException e) {
            throw ApiException.badRequest(e.getMessage());
        }
    }

    // -------------------------------------------------------------------- runs

    public RunView startRun(Principal p, String processId, Integer version, Map<String, Object> input) {
        requireExecution();
        requireAnywhere(p, Permission.RUN_START);
        StoredDefinition d = getVersionNoPerm(p, processId, version);
        if (!p.can(Permission.RUN_START, Studio.projectId(d.document()))) {
            throw ApiException.notFound("Published process '" + processId + "'" + (version == null ? "" : " v" + version));
        }
        ExecutionPlan plan;
        try {
            plan = ProcessCompiler.compile(ProcessMaps.fromMap(Studio.executable(d.document())));
        } catch (RuntimeException e) {
            throw new ApiException(ApiException.Code.VALIDATION_FAILED, "Stored process does not compile: " + e.getMessage());
        }
        return engine.start(p.tenantId(), p.userId(), processId, d.version(), plan, input == null ? Map.of() : input);
    }

    private StoredDefinition getVersionNoPerm(Principal p, String id, Integer version) {
        Optional<StoredDefinition> d = version == null ? store.getLatest(p.tenantId(), DefinitionKind.PROCESS, id)
                : store.getVersion(p.tenantId(), DefinitionKind.PROCESS, id, version);
        return d.orElseThrow(() -> ApiException.notFound("Published process '" + id + "'"
                + (version == null ? "" : " v" + version)));
    }

    /** The project a run belongs to: that of the process version it executes (immutable once published). */
    private String projectOfRun(String tenant, String processId, int version) {
        return store.getVersion(tenant, DefinitionKind.PROCESS, processId, version).map(d -> Studio.projectId(d.document())).orElse(null);
    }

    private boolean canOnRun(Principal p, Permission perm, RunView r) {
        return p.can(perm) || p.can(perm, projectOfRun(p.tenantId(), r.processId(), r.version()));
    }

    private boolean canOnRun(Principal p, Permission perm, String runId) {
        return engine.get(p.tenantId(), runId).map(r -> canOnRun(p, perm, r)).orElse(false);
    }

    public RunView getRun(Principal p, String runId) {
        requireAnywhere(p, Permission.RUN_READ);
        RunView r = engine.get(p.tenantId(), runId).orElseThrow(() -> ApiException.notFound("Run '" + runId + "'"));
        if (!canOnRun(p, Permission.RUN_READ, r)) {
            throw ApiException.notFound("Run '" + runId + "'");
        }
        return r;
    }

    public List<RunView> listRuns(Principal p, String processId, int limit) {
        requireAnywhere(p, Permission.RUN_READ);
        int max = Math.max(1, Math.min(limit, MAX_LIST));
        if (p.can(Permission.RUN_READ)) {
            return engine.list(p.tenantId(), processId, max);
        }
        // Project-scoped caller: over-read and keep only the runs of readable projects.
        List<RunView> out = new ArrayList<>();
        for (RunView r : engine.list(p.tenantId(), processId, MAX_LIST)) {
            if (out.size() >= max) {
                break;
            }
            if (canOnRun(p, Permission.RUN_READ, r)) {
                out.add(r);
            }
        }
        return out;
    }

    public void cancelRun(Principal p, String runId) {
        requireAnywhere(p, Permission.RUN_CANCEL);
        RunView r = engine.get(p.tenantId(), runId).orElseThrow(() -> ApiException.notFound("Run '" + runId + "'"));
        if (!canOnRun(p, Permission.RUN_CANCEL, r)) {
            throw ApiException.notFound("Run '" + runId + "'");
        }
        if (!engine.cancel(p.tenantId(), runId)) {
            throw new ApiException(ApiException.Code.CONFLICT, "Run '" + runId + "' cannot be cancelled in its current state");
        }
    }

    // ------------------------------------------------------------------- tasks

    /** Open human tasks of the caller's tenant (of readable projects, for project-scoped callers). */
    public List<TaskView> listTasks(Principal p, int limit) {
        requireAnywhere(p, Permission.RUN_READ);
        int max = Math.max(1, Math.min(limit, MAX_LIST));
        List<TaskView> out = new ArrayList<>();
        // The registry is not tenant-aware, so over-read and filter by run ownership.
        for (WaitRegistry.Registered r : waits.listByKind("human", MAX_LIST * 4)) {
            if (out.size() >= max) {
                break;
            }
            if (engine.get(p.tenantId(), r.runId()).isPresent() && canOnRun(p, Permission.RUN_READ, r.runId())) {
                out.add(ReferenceRunEngine.task(r.runId(), r.ticket()));
            }
        }
        return out;
    }

    public void completeTask(Principal p, String token, Map<String, Object> outputs) {
        requireExecution();
        requireAnywhere(p, Permission.TASK_COMPLETE);
        // Approval receipts are server-issued capabilities. Task outputs are supplied by the caller
        // and are copied into workflow variables, so accepting this reserved key would let a caller
        // smuggle a receipt into AgentActions through an ordinary process mapping.
        if (outputs != null && outputs.containsKey("approvalReceipt")) {
            throw ApiException.badRequest("approvalReceipt is server-managed and cannot be supplied in task outputs");
        }
        var reg = waits.find(token);
        if (reg.isEmpty() || !"human".equals(reg.get().ticket().kind())
                || engine.get(p.tenantId(), reg.get().runId()).isEmpty()
                || !canOnRun(p, Permission.TASK_COMPLETE, reg.get().runId())) {
            throw ApiException.notFound("Task");
        }
        Object configuredAssignee = reg.get().ticket().info().get("assignee");
        if (configuredAssignee != null
                && (!(configuredAssignee instanceof String assignee)
                        || assignee.isBlank()
                        || !assignee.equals(p.userId()))) {
            throw ApiException.forbidden(Permission.TASK_COMPLETE);
        }
        if (!engine.completeWait(p.tenantId(), token, outputs == null ? Map.of() : outputs)) {
            throw new ApiException(ApiException.Code.CONFLICT, "Task was already completed");
        }
    }

    // ---------------------------------------------------------------- messages

    /**
     * Delivers a correlated message to a waiting run of the caller's tenant, or
     * buffers it. The wait and the buffer are private to the tenant (the key is namespaced). A project-scoped caller may only
     * deliver to a run of its own project and cannot buffer (a buffered message is not tied to any project).
     */
    public String sendMessage(Principal p, String name, String correlationKey, Map<String, Object> payload) {
        requireExecution();
        requireAnywhere(p, Permission.MESSAGE_SEND);
        if (name == null || name.isBlank() || correlationKey == null) {
            throw ApiException.badRequest("name and correlationKey are required");
        }
        Map<String, Object> body = payload == null ? Map.of() : payload;
        correlationKey = tech.kayys.wayang.runtime.WaitRegistry.scoped(p.tenantId(), correlationKey); // private to the tenant
        var w = waits.findMessage(name, correlationKey);
        if (w.isPresent() && engine.get(p.tenantId(), w.get().runId()).isPresent()) {
            if (!canOnRun(p, Permission.MESSAGE_SEND, w.get().runId())) {
                throw ApiException.forbidden(Permission.MESSAGE_SEND);
            }
            if (engine.completeWait(p.tenantId(), w.get().ticket().token(), body)) {
                return "DELIVERED";
            }
        }
        require(p, Permission.MESSAGE_SEND);
        waits.bufferMessage(name, correlationKey, body);
        return "BUFFERED";
    }

    /** Fires due timers; normally called by a scheduler, exposed for admins and tests. */
    public int fireTimers(Principal p) {
        requireExecution();
        require(p, Permission.ADMIN);
        return engine.fireDueTimers();
    }

    // ------------------------------------------------------------------ events

    public AutoCloseable subscribe(Principal p, String runId, Consumer<RunEvent> listener) {
        requireAnywhere(p, Permission.RUN_READ);
        if (runId != null && (engine.get(p.tenantId(), runId).isEmpty() || !canOnRun(p, Permission.RUN_READ, runId))) {
            throw ApiException.notFound("Run '" + runId + "'");
        }
        if (p.can(Permission.RUN_READ) || runId != null) {
            return bus.subscribe(p.tenantId(), runId, listener);
        }
        // Project-scoped caller watching everything: deliver only events of runs in readable projects.
        Map<String, Boolean> allowed = new java.util.concurrent.ConcurrentHashMap<>();
        return bus.subscribe(p.tenantId(), null, e -> {
            if (e.runId() == null || allowed.computeIfAbsent(e.runId(), id -> canOnRun(p, Permission.RUN_READ, id))) {
                listener.accept(e);
            }
        });
    }

    // ----------------------------------------------------------------- helpers

    /** Held tenant-wide or on some project; callers then check or filter by project. */
    private static void requireAnywhere(Principal p, Permission perm) {
        if (p == null) {
            throw new ApiException(ApiException.Code.UNAUTHORIZED, "Not authenticated");
        }
        if (!p.canAnywhere(perm)) {
            throw ApiException.forbidden(perm);
        }
    }

    /** The permission for a definition in {@code projectId} (null = not in a project: tenant-wide only). */
    private static void requireIn(Principal p, Permission perm, String projectId) {
        requireAnywhere(p, perm);
        if (!p.can(perm, projectId)) {
            throw ApiException.forbidden(perm);
        }
    }

    /** Hides what the caller may not see: a definition outside their projects looks like it does not exist. */
    private static StoredDefinition visible(Principal p, Permission perm, StoredDefinition d,
            java.util.function.Supplier<ApiException> notFound) {
        if (!p.can(perm, Studio.projectId(d.document()))) {
            throw notFound.get();
        }
        return d;
    }

    private static void require(Principal p, Permission perm) {
        if (p == null) {
            throw new ApiException(ApiException.Code.UNAUTHORIZED, "Not authenticated");
        }
        if (!p.can(perm)) {
            throw ApiException.forbidden(perm);
        }
    }

    private static void checkId(String id) {
        if (id == null || !ID.matcher(id).matches()) {
            throw ApiException.badRequest("Invalid id; use 1-100 of letters, digits, '_', '.', '-'");
        }
    }

    private static void validateAgentPackageDependencies(Map<String, Object> document) {
        try {
            AgentPackageDependencyDeclaration.fromDefinition(document);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Invalid Agent Package dependency declaration: " + e.getMessage());
        }
    }

    private static void checkSize(Map<String, Object> doc) {
        if (doc == null) {
            throw ApiException.badRequest("Missing document");
        }
        if (Json.write(doc).length() > MAX_DOCUMENT_CHARS) {
            throw ApiException.badRequest("Document larger than " + MAX_DOCUMENT_CHARS + " characters");
        }
    }
}
