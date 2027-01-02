package tech.kayys.wayang.integration.camel;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import tech.kayys.wayang.integration.camel.storage.ConfinedFileStore;
import tech.kayys.wayang.integration.camel.storage.FileStoragePolicyResolver;
import tech.kayys.wayang.integration.ir.CanonicalIntegrationJson;
import tech.kayys.wayang.integration.ir.AggregatorOptions;
import tech.kayys.wayang.integration.ir.FileEndpointConfiguration;
import tech.kayys.wayang.integration.ir.IntegrationDefinition;
import tech.kayys.wayang.integration.spi.runtime.DeploymentReceipt;
import tech.kayys.wayang.integration.spi.runtime.DeploymentStatus;
import tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact;
import tech.kayys.wayang.integration.spi.runtime.IntegrationFailureException;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntime;
import tech.kayys.wayang.integration.spi.runtime.RuntimeConfiguration;
import tech.kayys.wayang.integration.spi.runtime.RuntimeDescriptor;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Isolated Camel runtime for the reviewed Integration IR subset and trusted endpoint providers.
 * It is not a general-purpose network connector runtime; each provider must declare and package its component.
 */
public final class CamelCoreIntegrationRuntime implements IntegrationRuntime {
    private static final String ENGINE_ID = "apache-camel-core";
    private static final Set<String> ALLOWED_CONFIGURATION = Set.of("runtime.id", "runtime.shutdown-timeout-seconds");
    private static final long DEFAULT_SHUTDOWN_TIMEOUT_SECONDS = 45;
    private static final long MIN_SHUTDOWN_TIMEOUT_SECONDS = 1;
    private static final long MAX_SHUTDOWN_TIMEOUT_SECONDS = 300;
    private static final int MAX_TRANSFORMED_BODY_LENGTH = 1_048_576;
    private static final int MAX_TRACKED_FILE_DELIVERIES = 100_000;

    private final CamelContext camelContext;
    private final CamelRouteCompiler compiler;
    private final ObjectMapper objectMapper;
    private final RuntimeDescriptor descriptor;
    private final ConfinedFileStore fileStore;
    private final Map<String, DeploymentEntry> deployments = new ConcurrentHashMap<>();
    private final Map<String, List<BoundedAggregationRepository>> aggregationRepositories = new ConcurrentHashMap<>();
    private final Map<DeploymentIdentity, DeploymentEntry> activeDeployments = new ConcurrentHashMap<>();
    private final Object lifecycleLock = new Object();
    private volatile boolean closed;

    public CamelCoreIntegrationRuntime(RuntimeConfiguration configuration) {
        this(configuration, null, CamelExtensionRegistry.discover(CamelCoreIntegrationRuntime.class.getClassLoader()));
    }

    public CamelCoreIntegrationRuntime(RuntimeConfiguration configuration,
                                       FileStoragePolicyResolver fileStoragePolicyResolver) {
        this(configuration, fileStoragePolicyResolver, CamelExtensionRegistry.builtIns());
    }

    /**
     * Creates a runtime with an explicitly supplied, immutable extension capability registry.
     * The two-argument constructor remains source-compatible for existing deployments.
     */
    public CamelCoreIntegrationRuntime(RuntimeConfiguration configuration,
                                       FileStoragePolicyResolver fileStoragePolicyResolver,
                                       CamelExtensionRegistry extensionRegistry) {
        if (configuration == null) {
            throw new IllegalArgumentException("configuration must not be null");
        }
        if (!ALLOWED_CONFIGURATION.containsAll(configuration.properties().keySet())) {
            throw new IllegalArgumentException("Unsupported Camel runtime configuration key");
        }
        String runtimeId = configuration.properties().getOrDefault("runtime.id", "camel-core-default");
        long shutdownTimeoutSeconds = parseShutdownTimeout(configuration.properties().get("runtime.shutdown-timeout-seconds"));
        this.camelContext = new DefaultCamelContext();
        this.camelContext.getShutdownStrategy().setTimeout(shutdownTimeoutSeconds);
        this.compiler = new CamelRouteCompiler(java.util.Objects.requireNonNull(extensionRegistry, "extensionRegistry"));
        this.fileStore = fileStoragePolicyResolver == null ? null : new ConfinedFileStore(fileStoragePolicyResolver);
        JsonFactory jsonFactory = JsonFactory.builder()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .build();
        this.objectMapper = new ObjectMapper(jsonFactory)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        String camelVersion = CamelContext.class.getPackage().getImplementationVersion();
        Set<String> capabilities = new java.util.HashSet<>(this.compiler.extensionRegistry().executableCapabilityIds());
        this.compiler.patternCompilerRegistry().patternIds().forEach(id -> capabilities.add("pattern:" + id));
        if (fileStore == null) {
            capabilities.remove("endpoint:file");
        } else {
            capabilities.remove("endpoint:file");
            capabilities.add("endpoint:file.consumer");
            capabilities.add("endpoint:file.producer");
        }
        capabilities.addAll(Set.of("lifecycle:deploy", "lifecycle:undeploy", "lifecycle:inspect"));
        this.descriptor = new RuntimeDescriptor(runtimeId, ENGINE_ID,
                camelVersion == null ? "4.22.3" : camelVersion, capabilities);
    }

    @Override
    public RuntimeDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public CompletionStage<DeploymentReceipt> deploy(IntegrationArtifact artifact) {
        try {
            return CompletableFuture.completedFuture(deployNow(artifact));
        } catch (Exception exception) {
            return CompletableFuture.failedFuture(exception);
        }
    }

    private DeploymentReceipt deployNow(IntegrationArtifact artifact) throws Exception {
        if (artifact == null) {
            throw new IllegalArgumentException("artifact must not be null");
        }
        synchronized (lifecycleLock) {
            ensureOpen();
            IntegrationDefinition definition = objectMapper.readValue(
                    artifact.canonicalDefinitionJson(), IntegrationDefinition.class);
            String canonicalJson = CanonicalIntegrationJson.serialize(definition);
            if (!canonicalJson.equals(artifact.canonicalDefinitionJson())) {
                throw new IllegalArgumentException("Artifact JSON is valid but not in canonical Integration IR form");
            }
            if (definition.schemaVersion() != artifact.schemaVersion()
                    || !definition.integrationId().equals(artifact.integrationId())
                    || !definition.version().equals(artifact.version())) {
                throw new IllegalArgumentException("Artifact metadata does not match its canonical Integration IR");
            }

            DeploymentIdentity identity = new DeploymentIdentity(
                    artifact.tenantId(), artifact.integrationId(), artifact.version());
            DeploymentEntry existing = activeDeployments.get(identity);
            if (existing != null) {
                if (existing.status == DeploymentStatus.ACTIVE) {
                    if (existing.definitionDigest.equals(artifact.definitionDigest())) {
                        return existing.receipt;
                    }
                    throw new IllegalStateException(
                            "An active deployment already exists for this tenant, integration, and version");
                }
                if (existing.status != DeploymentStatus.STOPPED) {
                    throw new IllegalStateException(
                            "A prior deployment for this tenant, integration, and version must be stopped first");
                }
                activeDeployments.remove(identity, existing);
            }

            String deploymentId = UUID.randomUUID().toString();
            List<CamelRouteCompiler.CompiledRoute> routes = compiler.compile(
                    definition, artifact.tenantId(), deploymentId);
            boolean fileExecutionRequired = routes.stream().anyMatch(route ->
                    route.fileSource() != null || !route.fileTargets().isEmpty());
            if (fileExecutionRequired && fileStore == null) {
                throw new IllegalStateException("File endpoints require an operator-configured FileStoragePolicyResolver");
            }
            List<String> routeIds = new ArrayList<>();
            Map<String, CamelRouteCompiler.CompiledFileTarget> fileTargets = new LinkedHashMap<>();
            for (CamelRouteCompiler.CompiledRoute route : routes) {
                routeIds.add(route.routeId());
                for (CamelRouteCompiler.CompiledFileTarget target : route.fileTargets()) {
                    CamelRouteCompiler.CompiledFileTarget previous = fileTargets.putIfAbsent(target.targetUri(), target);
                    if (previous != null && !previous.configuration().equals(target.configuration())) {
                        throw new IllegalArgumentException("Conflicting file producer declarations target the same endpoint");
                    }
                    if (previous == null) routeIds.add(target.routeId());
                }
            }
            for (CamelRouteCompiler.CompiledRoute route : routes) {
                if (route.fileSource() != null) {
                    fileStore.validate(artifact.tenantId(), route.fileSource());
                }
                for (CamelRouteCompiler.CompiledFileTarget target : route.fileTargets()) {
                    fileStore.validate(artifact.tenantId(), target.configuration());
                }
            }
            Set<String> processedFiles = ConcurrentHashMap.newKeySet();
            List<BoundedAggregationRepository> deploymentAggregationRepositories = new ArrayList<>();

            try {
                camelContext.addRoutes(new RouteBuilder() {
                    @Override
                    public void configure() {
                        for (CamelRouteCompiler.CompiledRoute route : routes) {
                            org.apache.camel.model.RouteDefinition camelRoute = from(route.sourceUri())
                                    .routeId(route.routeId());
                            if (route.retryPolicy().maxAttempts() > 1) {
                                var retry = route.retryPolicy();
                                var errorHandler = defaultErrorHandler()
                                        .maximumRedeliveries(retry.maxAttempts() - 1)
                                        .retryWhile(new org.apache.camel.Expression() {
                                            @Override
                                            public <T> T evaluate(Exchange exchange, Class<T> type) {
                                                return type.cast(shouldRetry(exchange, retry.maxAttempts()));
                                            }
                                        });
                                if (retry.initialDelayMillis() > 0) {
                                    errorHandler.redeliveryDelay(retry.initialDelayMillis())
                                            .maximumRedeliveryDelay(retry.maxDelayMillis())
                                            .useExponentialBackOff()
                                            .backOffMultiplier(retry.multiplier());
                                }
                                camelRoute.errorHandler(errorHandler);
                            }

                            if (route.fileSource() != null) {
                                if (route.choice() != null || route.fanOut() != null
                                        || route.dynamicRouter() != null || route.routingSlip() != null) {
                                    throw new IllegalArgumentException(
                                            "File consumers cannot be combined with router/fan-out patterns in this adapter slice");
                                }
                                camelRoute.split(new org.apache.camel.Expression() {
                                    @Override
                                    public <T> T evaluate(Exchange exchange, Class<T> type) {
                                        try {
                                            return type.cast(fileStore.list(artifact.tenantId(), route.fileSource(),
                                                    fileName -> {
                                                        String key = route.routeId() + "\\u0000" + fileName;
                                                        if (processedFiles.contains(key)) return false;
                                                        if (processedFiles.size() >= MAX_TRACKED_FILE_DELIVERIES) {
                                                            throw new IllegalStateException(
                                                                    "Per-deployment in-memory file delivery ledger is full");
                                                        }
                                                        return true;
                                                    }));
                                        } catch (java.io.IOException failure) {
                                            throw new IllegalStateException("Unable to poll governed file endpoint", failure);
                                        }
                                    }
                                }).process(exchange -> {
                                    String fileName = exchange.getMessage().getBody(String.class);
                                    ByteArrayOutputStream payload = new ByteArrayOutputStream();
                                    fileStore.read(artifact.tenantId(), route.fileSource(), fileName, payload);
                                    exchange.getMessage().setBody(payload.toByteArray());
                                    exchange.getMessage().setHeader("CamelFileName", fileName);
                                }).to(route.targetUris().toArray(String[]::new))
                                  .process(exchange -> {
                                      String fileName = exchange.getMessage().getHeader("CamelFileName", String.class);
                                      processedFiles.add(route.routeId() + "\\u0000" + fileName);
                                  });
                                continue;
                            }

                            if (route.aggregator() != null) {
                                CamelRouteCompiler.CompiledAggregator compiled = route.aggregator();
                                AggregatorOptions options = compiled.options();
                                BoundedAggregationRepository repository =
                                        new BoundedAggregationRepository(options.maxGroups());
                                deploymentAggregationRepositories.add(repository);
                                org.apache.camel.AggregationStrategy strategy = aggregationStrategy(options);
                                var aggregate = camelRoute.aggregate(new org.apache.camel.Expression() {
                                    @Override
                                    public <T> T evaluate(Exchange exchange, Class<T> type) {
                                        Object value = exchange.getMessage().getHeader(options.correlationHeader());
                                        if (!(value instanceof String key) || key.isBlank() || key.length() > 256) {
                                            throw new IllegalArgumentException(
                                                    "wayang.aggregator requires a non-blank String correlation header of at most 256 characters");
                                        }
                                        return type.cast(compiled.scopeId() + ":" + key);
                                    }
                                }, strategy);
                                aggregate.aggregationRepository(repository);
                                aggregate.optimisticLocking();
                                aggregate.optimisticLockingSyncRetry();
                                aggregate.optimisticLockRetryPolicy(
                                        new org.apache.camel.processor.aggregate.OptimisticLockRetryPolicy()
                                                .maximumRetries(16).retryDelay(10).maximumRetryDelay(250));
                                if (options.completionSize() > 0) aggregate.completionSize(options.completionSize());
                                if (options.completionTimeoutMillis() > 0) {
                                    aggregate.completionTimeout(options.completionTimeoutMillis());
                                }
                                aggregate.to(route.targetUris().getFirst());
                            } else if (route.fanOut() != null) {
                                CamelRouteCompiler.CompiledFanOut fanOut = route.fanOut();
                                if (fanOut.multicast()) {
                                    var multicast = camelRoute.multicast();
                                    if (fanOut.parallelProcessing()) multicast.parallelProcessing();
                                    if (fanOut.stopOnException()) multicast.stopOnException();
                                    if (fanOut.timeoutMillis() > 0) multicast.timeout(fanOut.timeoutMillis());
                                    fanOut.targetUris().forEach(multicast::to);
                                    multicast.end();
                                } else {
                                    String recipients = String.join(",", fanOut.targetUris());
                                    var recipientList = camelRoute.recipientList(constant(recipients));
                                    if (fanOut.parallelProcessing()) recipientList.parallelProcessing();
                                    if (fanOut.stopOnException()) recipientList.stopOnException();
                                    if (fanOut.timeoutMillis() > 0) recipientList.timeout(fanOut.timeoutMillis());
                                }
                            } else if (route.dynamicRouter() != null) {
                                CamelRouteCompiler.CompiledDynamicRouter dynamic = route.dynamicRouter();
                                String hopProperty = "wayang.dynamic-router.hops." + route.routeId();
                                camelRoute.dynamicRouter(new org.apache.camel.Expression() {
                                    @Override
                                    public <T> T evaluate(Exchange exchange, Class<T> type) {
                                        Object destination = exchange.getMessage().getHeader(dynamic.destinationHeader());
                                        if (destination == null) return null;
                                        if (!(destination instanceof String endpointId)) {
                                            throw new IllegalArgumentException(
                                                    "Dynamic router destination header must contain a String endpoint ID");
                                        }
                                        if (endpointId.isBlank()) return null;
                                        String uri = dynamic.allowedUris().get(endpointId);
                                        if (uri == null) {
                                            throw new IllegalArgumentException(
                                                    "Dynamic router destination is not in the deployment allowlist");
                                        }
                                        Integer previous = exchange.getProperty(hopProperty, Integer.class);
                                        int hops = previous == null ? 1 : previous + 1;
                                        if (hops > dynamic.maxHops()) {
                                            throw new IllegalStateException(
                                                    "Dynamic router exceeded its configured maximum hop count");
                                        }
                                        exchange.setProperty(hopProperty, hops);
                                        exchange.getMessage().removeHeader(dynamic.destinationHeader());
                                        return type.cast(uri);
                                    }
                                });
                            } else if (route.routingSlip() != null) {
                                if (!route.routingSlip().isEmpty()) camelRoute.routingSlip(constant(route.routingSlip()));
                            } else if (route.choice() != null) {
                                var choice = camelRoute.choice();
                                for (CamelRouteCompiler.CompiledBranch branch : route.choice().branches()) {
                                    org.apache.camel.Predicate predicate = branch.kind().isHeaderPredicate()
                                            ? new HeaderEqualsPredicate(branch.kind(), branch.headerName(), branch.expectedValue())
                                            : new BodyJsonPathPredicate(branch.kind(), branch.jsonPath(), branch.expectedValue());
                                    choice.when(predicate).to(branch.targetUri());
                                }
                                choice.otherwise().to(route.choice().defaultTargetUri());
                            } else if (route.actions().isEmpty()) {
                                route.targetUris().forEach(camelRoute::to);
                            } else {
                                for (CamelRouteCompiler.CompiledAction action : route.actions()) {
                                    switch (action.kind()) {
                                        case "send" -> camelRoute.to(action.targetUri());
                                        case "json-transform" -> camelRoute.process(exchange -> {
                                            Object body = exchange.getMessage().getBody();
                                            if (!(body instanceof String json)) {
                                                throw new IllegalArgumentException(
                                                        "wayang.json-transform requires a non-null JSON String body");
                                            }
                                            exchange.getMessage().setBody(transformJson(json, action));
                                        });
                                        case "filter" -> camelRoute.process(exchange -> {
                                            if (!new HeaderEqualsPredicate(action.headerName(), action.expectedValue())
                                                    .matches(exchange)) exchange.setRouteStop(true);
                                        });
                                        case "split" -> {
                                            var options = action.splitOptions();
                                            if (options == null) {
                                                throw new IllegalStateException("Compiler emitted a split action without SplitOptions");
                                            }
                                            var split = camelRoute.split(new BoundedSplitExpression(options));
                                            if (options.streaming()) split.streaming();
                                            if (options.parallelProcessing()) split.parallelProcessing();
                                            split.end();
                                        }
                                        case "transform" -> camelRoute.process(exchange -> {
                                            Object body = exchange.getMessage().getBody();
                                            if (!(body instanceof String text)) {
                                                throw new IllegalArgumentException(
                                                        "wayang.transform requires a non-null String message body");
                                            }
                                            exchange.getMessage().setBody(transformBody(text, action));
                                        });
                                        default -> throw new IllegalStateException(
                                                "Compiler emitted an unknown action kind");
                                    }
                                }
                            }
                        }
                        for (CamelRouteCompiler.CompiledFileTarget target : fileTargets.values()) {
                            from(target.targetUri()).routeId(target.routeId()).process(exchange -> {
                                String fileName = exchange.getMessage().getHeader("CamelFileName", String.class);
                                Object body = exchange.getMessage().getBody();
                                InputStream input = exchange.getContext().getTypeConverter()
                                        .mandatoryConvertTo(InputStream.class, exchange, body);
                                if (input == null) {
                                    throw new IllegalArgumentException("File producer requires a non-null message body");
                                }
                                long length;
                                try (input) {
                                    length = fileStore.write(artifact.tenantId(), target.configuration(), fileName, input);
                                }
                                exchange.getMessage().setHeader("CamelFileLength", length);
                            });
                        }
                    }
                });
                if (!camelContext.isStarted()) {
                    camelContext.start();
                }
            } catch (Exception failure) {
                deploymentAggregationRepositories.forEach(BoundedAggregationRepository::clear);
                for (String routeId : routeIds) {
                    try {
                        removeRouteIfPresent(routeId);
                    } catch (Exception cleanupFailure) {
                        failure.addSuppressed(cleanupFailure);
                    }
                }
                throw failure;
            }

            if (!deploymentAggregationRepositories.isEmpty()) {
                aggregationRepositories.put(deploymentId, List.copyOf(deploymentAggregationRepositories));
            }
            DeploymentReceipt receipt = new DeploymentReceipt(deploymentId, artifact.integrationId(),
                    artifact.version(), DeploymentStatus.ACTIVE, Instant.now());
            DeploymentEntry entry = new DeploymentEntry(identity, artifact.definitionDigest(),
                    routeIds, receipt);
            deployments.put(deploymentId, entry);
            activeDeployments.put(identity, entry);
            return receipt;
        }
    }


    private static org.apache.camel.AggregationStrategy aggregationStrategy(AggregatorOptions options) {
        return new org.apache.camel.AggregationStrategy() {
            @Override
            public Exchange aggregate(Exchange oldExchange, Exchange newExchange) {
                if (newExchange == null) return oldExchange;
                Object incoming = newExchange.getMessage().getBody();
                Object snapshot;
                int incomingBytes;
                if (incoming instanceof String text) {
                    incomingBytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
                    snapshot = text;
                } else if (incoming instanceof byte[] bytes) {
                    incomingBytes = bytes.length;
                    snapshot = bytes.clone();
                } else {
                    throw new IllegalArgumentException(
                            "wayang.aggregator accepts only String or byte[] message bodies");
                }
                if (incomingBytes > 1_048_576) {
                    throw new IllegalArgumentException("wayang.aggregator item exceeds the 1 MiB limit");
                }

                Integer storedCount = oldExchange == null ? null
                        : oldExchange.getProperty("wayang.aggregate.message-count", Integer.class);
                Long storedBytes = oldExchange == null ? null
                        : oldExchange.getProperty("wayang.aggregate.body-bytes", Long.class);
                int previousCount = storedCount == null ? 0 : storedCount;
                long previousBytes = storedBytes == null ? 0L : storedBytes;
                int nextCount = previousCount + 1;
                long nextBytes = previousBytes + incomingBytes;
                if (nextCount > options.maxMessagesPerGroup() || nextBytes > 16L * 1_048_576) {
                    throw new IllegalArgumentException(
                            "wayang.aggregator group exceeds its message-count or 16 MiB payload limit");
                }

                Exchange result = newExchange;
                switch (options.strategy()) {
                    case GROUPED_BODIES -> {
                        List<Object> bodies = new ArrayList<>();
                        if (oldExchange != null) {
                            Object previous = oldExchange.getMessage().getBody();
                            if (!(previous instanceof List<?> values)) {
                                throw new IllegalStateException("GROUPED_BODIES aggregation state is not a List");
                            }
                            bodies.addAll(values);
                        }
                        bodies.add(snapshot);
                        result.getMessage().setBody(bodies);
                    }
                    case CONCATENATED_TEXT -> {
                        if (!(snapshot instanceof String text)) {
                            throw new IllegalArgumentException("CONCATENATED_TEXT accepts only String bodies");
                        }
                        String previous = oldExchange == null ? "" : oldExchange.getMessage().getBody(String.class);
                        result.getMessage().setBody(previous + text);
                    }
                    case LATEST -> result.getMessage().setBody(snapshot);
                }
                result.setProperty("wayang.aggregate.message-count", nextCount);
                result.setProperty("wayang.aggregate.body-bytes", nextBytes);
                return result;
            }

            @Override
            public void timeout(Exchange exchange, int index, int total, long timeout) {
                exchange.setProperty("wayang.aggregate.completion-reason", "timeout");
            }

            @Override
            public void onCompletion(Exchange exchange) {
                Integer count = exchange.getProperty("wayang.aggregate.message-count", Integer.class);
                int aggregateSize = count == null ? 1 : count;
                exchange.getMessage().setHeader("Wayang-Aggregation-Size", aggregateSize);
                String reason = exchange.getProperty("wayang.aggregate.completion-reason", String.class);
                if (reason == null) {
                    boolean sizeReached = options.completionSize() > 0
                            && aggregateSize >= options.completionSize();
                    reason = sizeReached ? "size" : "timeout";
                }
                exchange.getMessage().setHeader("Wayang-Aggregation-Completion-Reason", reason);
            }
        };
    }

    private String transformJson(String json, CamelRouteCompiler.CompiledAction action) throws Exception {
        if (json.length() > MAX_TRANSFORMED_BODY_LENGTH) {
            throw new IllegalArgumentException("wayang.json-transform input exceeds the 1 MiB body limit");
        }
        com.fasterxml.jackson.databind.JsonNode parsed = objectMapper.readTree(json);
        if (!(parsed instanceof com.fasterxml.jackson.databind.node.ObjectNode root)) {
            throw new IllegalArgumentException("wayang.json-transform requires a JSON object at the document root");
        }
        String[] segments = action.value().split("\\.");
        com.fasterxml.jackson.databind.node.ObjectNode parent = root;
        for (int i = 0; i < segments.length - 1; i++) {
            com.fasterxml.jackson.databind.JsonNode child = parent.get(segments[i]);
            if (child == null && "set".equals(action.operation())) {
                com.fasterxml.jackson.databind.node.ObjectNode created = objectMapper.createObjectNode();
                parent.set(segments[i], created);
                parent = created;
            } else if (child instanceof com.fasterxml.jackson.databind.node.ObjectNode object) {
                parent = object;
            } else {
                throw new IllegalArgumentException("JSON path traverses a missing or non-object property: " + segments[i]);
            }
        }
        String leaf = segments[segments.length - 1];
        switch (action.operation()) {
            case "set" -> parent.set(leaf, objectMapper.readTree(action.replacement()));
            case "remove" -> parent.remove(leaf);
            case "rename" -> {
                com.fasterxml.jackson.databind.JsonNode source = parent.get(leaf);
                if (source == null) throw new IllegalArgumentException("JSON rename source property does not exist");
                String destination = action.replacement().substring(action.replacement().lastIndexOf('.') + 1);
                if (parent.has(destination)) {
                    throw new IllegalArgumentException("JSON rename destination property already exists");
                }
                parent.set(destination, source.deepCopy());
                parent.remove(leaf);
            }
            default -> throw new IllegalStateException("Compiler emitted an unknown JSON transform operation");
        }
        String result = objectMapper.writeValueAsString(root);
        if (result.length() > MAX_TRANSFORMED_BODY_LENGTH) {
            throw new IllegalArgumentException("wayang.json-transform output exceeds the 1 MiB body limit");
        }
        return result;
    }

    private static long parseShutdownTimeout(String configured) {
        if (configured == null) return DEFAULT_SHUTDOWN_TIMEOUT_SECONDS;
        final long timeout;
        try { timeout = Long.parseLong(configured); }
        catch (NumberFormatException exception) {
            throw new IllegalArgumentException("runtime.shutdown-timeout-seconds must be an integer", exception);
        }
        if (timeout < MIN_SHUTDOWN_TIMEOUT_SECONDS || timeout > MAX_SHUTDOWN_TIMEOUT_SECONDS) {
            throw new IllegalArgumentException("runtime.shutdown-timeout-seconds must be between 1 and 300");
        }
        return timeout;
    }

    private static String transformBody(String body, CamelRouteCompiler.CompiledAction action) {
        if (body.length() > MAX_TRANSFORMED_BODY_LENGTH) {
            throw new IllegalArgumentException("wayang.transform input exceeds the 1 MiB body limit");
        }
        String operation = action.operation();
        if ("prefix".equals(operation) || "suffix".equals(operation)) {
            long resultLength = (long) body.length() + action.value().length();
            if (resultLength > MAX_TRANSFORMED_BODY_LENGTH) {
                throw new IllegalArgumentException("wayang.transform output exceeds the 1 MiB body limit");
            }
        } else if ("replace".equals(operation)) {
            int occurrences = 0;
            for (int index = 0; (index = body.indexOf(action.search(), index)) >= 0;
                 index += action.search().length()) {
                occurrences++;
            }
            long resultLength = (long) body.length()
                    + (long) occurrences * (action.replacement().length() - action.search().length());
            if (resultLength > MAX_TRANSFORMED_BODY_LENGTH) {
                throw new IllegalArgumentException("wayang.transform output exceeds the 1 MiB body limit");
            }
        }
        String transformed = switch (operation) {
            case "uppercase" -> body.toUpperCase(java.util.Locale.ROOT);
            case "lowercase" -> body.toLowerCase(java.util.Locale.ROOT);
            case "trim" -> body.trim();
            case "prefix" -> action.value() + body;
            case "suffix" -> body + action.value();
            case "replace" -> body.replace(action.search(), action.replacement());
            default -> throw new IllegalStateException("Compiler emitted an unknown transform operation");
        };
        if (transformed.length() > MAX_TRANSFORMED_BODY_LENGTH) {
            throw new IllegalArgumentException("wayang.transform output exceeds the 1 MiB body limit");
        }
        return transformed;
    }

    private static boolean shouldRetry(Exchange exchange, int maxAttempts) {
        Integer redeliveryCounter = exchange.getMessage()
                .getHeader(Exchange.REDELIVERY_COUNTER, Integer.class);
        if (redeliveryCounter == null || redeliveryCounter >= maxAttempts) {
            return false;
        }

        Throwable failure = exchange.getException();
        if (failure == null) {
            failure = exchange.getProperty(Exchange.EXCEPTION_CAUGHT, Throwable.class);
        }
        Set<Throwable> visited = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        while (failure != null && visited.add(failure)) {
            if (failure instanceof IntegrationFailureException classified) {
                return classified.disposition() == IntegrationFailureException.Disposition.TRANSIENT;
            }
            failure = failure.getCause();
        }
        return false;
    }

    @Override
    public CompletionStage<Void> undeploy(String deploymentId) {
        try {
            synchronized (lifecycleLock) {
                ensureOpen();
                DeploymentEntry entry = deployments.get(deploymentId);
                if (entry == null) {
                    throw new IllegalArgumentException("Unknown deployment: " + deploymentId);
                }
                if (entry.status == DeploymentStatus.STOPPED) {
                    return CompletableFuture.completedFuture(null);
                }
                entry.status = DeploymentStatus.STOPPING;
                try {
                    for (String routeId : entry.routeIds) {
                        removeRouteIfPresent(routeId);
                    }
                    List<BoundedAggregationRepository> repositories = aggregationRepositories.remove(deploymentId);
                    if (repositories != null) repositories.forEach(BoundedAggregationRepository::clear);
                    entry.status = DeploymentStatus.STOPPED;
                    activeDeployments.remove(entry.identity, entry);
                    return CompletableFuture.completedFuture(null);
                } catch (Exception failure) {
                    entry.status = DeploymentStatus.FAILED;
                    return CompletableFuture.failedFuture(failure);
                }
            }
        } catch (Exception exception) {
            return CompletableFuture.failedFuture(exception);
        }
    }

    /**
     * Makes cleanup retryable: a route already removed by an earlier partial attempt is success.
     * A false remove result is tolerated only when a follow-up lookup confirms absence.
     */
    private void removeRouteIfPresent(String routeId) throws Exception {
        if (camelContext.getRoute(routeId) == null) {
            return;
        }
        // Camel's removeRoute contract requires the route to be stopped first. A
        // deployment may still be active here, so stop it explicitly before removal.
        // A route already removed by an earlier partial cleanup is handled above.
        camelContext.getRouteController().stopRoute(routeId);
        boolean removed = camelContext.removeRoute(routeId);
        if (!removed && camelContext.getRoute(routeId) != null) {
            throw new IllegalStateException("Camel route could not be removed: " + routeId);
        }
    }

    @Override
    public Optional<DeploymentStatus> status(String deploymentId) {
        DeploymentEntry entry = deployments.get(deploymentId);
        return entry == null ? Optional.empty() : Optional.of(entry.status);
    }

    @Override
    public tech.kayys.wayang.integration.spi.runtime.DeploymentInspection inspectDeployment(
            String deploymentId) {
        if (deploymentId == null || deploymentId.isBlank()) {
            throw new IllegalArgumentException("deploymentId must not be blank");
        }
        DeploymentEntry entry = deployments.get(deploymentId);
        return entry == null
                ? tech.kayys.wayang.integration.spi.runtime.DeploymentInspection.notFound()
                : tech.kayys.wayang.integration.spi.runtime.DeploymentInspection.present(entry.status);
    }

    @Override
    public void close() {
        synchronized (lifecycleLock) {
            if (closed) {
                return;
            }
            try {
                camelContext.stop();
                aggregationRepositories.values().forEach(repositories ->
                        repositories.forEach(BoundedAggregationRepository::clear));
                aggregationRepositories.clear();
                deployments.values().forEach(entry -> entry.status = DeploymentStatus.STOPPED);
                activeDeployments.clear();
                closed = true;
            } catch (Exception exception) {
                throw new IllegalStateException("Unable to stop Camel integration runtime", exception);
            }
        }
    }

    CamelContext camelContext() {
        return camelContext;
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Camel integration runtime is closed");
        }
    }

    private record DeploymentIdentity(String tenantId, String integrationId, String version) {
    }

    private static final class DeploymentEntry {
        private final DeploymentIdentity identity;
        private final String definitionDigest;
        private final List<String> routeIds;
        private final DeploymentReceipt receipt;
        private volatile DeploymentStatus status = DeploymentStatus.ACTIVE;

        private DeploymentEntry(DeploymentIdentity identity, String definitionDigest,
                                List<String> routeIds, DeploymentReceipt receipt) {
            this.identity = identity;
            this.definitionDigest = definitionDigest;
            this.routeIds = List.copyOf(routeIds);
            this.receipt = receipt;
        }
    }
}
