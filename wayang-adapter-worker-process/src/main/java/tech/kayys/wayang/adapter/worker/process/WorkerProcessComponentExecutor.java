package tech.kayys.wayang.adapter.worker.process;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import com.fasterxml.jackson.databind.ObjectMapper;

import tech.kayys.wayang.runtime.ComponentExecutionResult;
import tech.kayys.wayang.runtime.ComponentExecutor;
import tech.kayys.wayang.runtime.ExecutionRequest;
import tech.kayys.wayang.runtime.RuntimeEventListener;
import tech.kayys.wayang.runtime.RuntimeLifecycleEvent;
import tech.kayys.wayang.worker.process.launch.WorkerProcessConfiguration;
import tech.kayys.wayang.worker.process.protocol.WorkerProcessHandshake;
import tech.kayys.wayang.worker.process.protocol.WorkerProcessDrainCoordinator;
import tech.kayys.wayang.worker.process.protocol.WorkerProcessDrainResult;
import tech.kayys.wayang.worker.process.protocol.WorkerProcessInvocationException;
import tech.kayys.wayang.worker.process.protocol.WorkerProcessInvocationResult;
import tech.kayys.wayang.worker.process.protocol.WorkerProcessInvoker;
import tech.kayys.wayang.worker.process.protocol.WorkerProcessProtocolException;
import tech.kayys.wayang.worker.process.session.WorkerProcessSession;
import tech.kayys.wayang.worker.process.session.WorkerProcessSessionState;

/**
 * ComponentExecutor adapter for one operator-selected local worker implementation.
 *
 * <p>The executor owns its worker session. It forwards only explicitly allowlisted
 * input names; component configuration is never forwarded. The host remains
 * responsible for package resolution, retry policy, and process placement.</p>
 */
public final class WorkerProcessComponentExecutor implements ComponentExecutor, AutoCloseable {
    public static final String EXECUTOR_ID = "wayang.worker-process";

    private static final java.util.Set<String> REQUEST_REJECTIONS = java.util.Set.of(
            "INVALID_REQUEST", "UNSUPPORTED_PROTOCOL", "UNSUPPORTED_CAPABILITY",
            "INCOMPATIBLE_SCHEMA", "UNAUTHORIZED");

    private final WorkerProcessComponentBinding binding;
    private final WorkerProcessSession session;
    private final WorkerProcessInvoker invoker;
    private final ObjectMapper mapper;
    private final WorkerProcessInvocationRequestFactory requestFactory;
    private final WorkerRuntimeEventPublisher events;
    private final AtomicBoolean unhealthyEventPublished = new AtomicBoolean();
    private final AtomicBoolean closedEventPublished = new AtomicBoolean();

    private WorkerProcessComponentExecutor(WorkerProcessComponentBinding binding,
            WorkerProcessSession session, WorkerProcessInvoker invoker, ObjectMapper mapper,
            WorkerRuntimeEventPublisher events) {
        this.binding = Objects.requireNonNull(binding, "binding");
        this.session = Objects.requireNonNull(session, "session");
        this.invoker = Objects.requireNonNull(invoker, "invoker");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.requestFactory = new WorkerProcessInvocationRequestFactory(mapper);
        this.events = Objects.requireNonNull(events, "events");
    }

    /** Starts and handshakes the operator-configured executable before exposing the executor. */
    public static WorkerProcessComponentExecutor start(WorkerProcessConfiguration configuration,
            WorkerProcessComponentBinding binding) throws IOException, InterruptedException {
        return start(configuration, binding,
                new WorkerRuntimeEventPublisher(RuntimeEventListener.NOOP));
    }

    static WorkerProcessComponentExecutor start(WorkerProcessConfiguration configuration,
            WorkerProcessComponentBinding binding, WorkerRuntimeEventPublisher events)
            throws IOException, InterruptedException {
        Objects.requireNonNull(configuration, "configuration");
        Objects.requireNonNull(binding, "binding");
        Objects.requireNonNull(events, "events");
        WorkerProcessSession session = WorkerProcessSession.start(configuration);
        try {
            new WorkerProcessHandshake().perform(session, binding.expectation());
            WorkerProcessComponentExecutor executor = new WorkerProcessComponentExecutor(binding, session,
                    new WorkerProcessInvoker(), new ObjectMapper(), events);
            events.publish(RuntimeLifecycleEvent.Type.COMPONENT_READY, binding.componentId(), "READY", null);
            return executor;
        } catch (IOException | InterruptedException | RuntimeException failure) {
            try {
                session.close();
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    @Override
    public String executorId() {
        return EXECUTOR_ID;
    }

    @Override
    public ComponentExecutionResult execute(ExecutionRequest request) {
        Objects.requireNonNull(request, "request");
        if (!binding.componentId().equals(request.componentId())) {
            return new ComponentExecutionResult.Rejected("COMPONENT_BINDING_MISMATCH",
                    "Worker executor is not bound to component '" + request.componentId() + "'");
        }
        if (!binding.componentVersion().equals(request.componentVersion())) {
            return new ComponentExecutionResult.Rejected("COMPONENT_VERSION_MISMATCH",
                    "Worker executor version does not match the resolved component version");
        }
        if (!health().healthy()) {
            events.publish(RuntimeLifecycleEvent.Type.INVOCATION_REJECTED, binding.componentId(),
                    "UNHEALTHY", "WORKER_UNAVAILABLE");
            return new ComponentExecutionResult.Failed(
                    "Worker process is unavailable; new invocation was not dispatched", false);
        }

        Map<String, Object> projected = new LinkedHashMap<>();
        for (String name : binding.allowedInputNames()) {
            if (request.inputs().containsKey(name)) projected.put(name, request.inputs().get(name));
        }

        try {
            boolean workerIdempotent = session.workerDescription().capabilities().stream()
                    .filter(capability -> capability.capabilityId().equals(binding.capabilityId())
                            && capability.versions().contains(binding.capabilityVersion())
                            && capability.implementationId().equals(binding.implementationId()))
                    .findFirst().map(capability -> capability.idempotent()).orElse(false);
            String requestJson = requestFactory.create(request, binding, projected,
                    workerIdempotent, session.invocationTimeout());
            WorkerProcessInvocationResult result = invoker.invoke(session, binding.expectation(), requestJson);
            if (result.succeeded()) {
                try {
                    return new ComponentExecutionResult.Completed(
                            WorkerProcessValueCodec.decodeOutputs(mapper, result.responseJson()));
                } catch (IOException unsupportedOutput) {
                    return new ComponentExecutionResult.Failed(
                            "Worker completed but its outputs could not be consumed by this adapter", false);
                }
            }
            if (REQUEST_REJECTIONS.contains(result.errorCode())) {
                return new ComponentExecutionResult.Rejected(result.errorCode(), result.errorMessage());
            }
            boolean retrySafe = result.retryable() && workerIdempotent
                    && request.metadata().idempotencyKey() != null
                    && !request.metadata().idempotencyKey().isBlank();
            return new ComponentExecutionResult.Failed(
                    "Worker reported terminal failure [" + result.errorCode() + "]", retrySafe);
        } catch (WorkerProcessInvocationException failure) {
            // Core marks and terminates a worker after an unknown post-dispatch outcome.
            // Publish that state here: health polling cannot infer the transition once
            // Core has already moved the session out of READY.
            publishUnhealthy("INVOCATION_OUTCOME_UNKNOWN");
            return new ComponentExecutionResult.Failed(
                    "Worker invocation outcome is unknown; automatic retry suppressed", false);
        } catch (WorkerProcessProtocolException | IllegalArgumentException failure) {
            return new ComponentExecutionResult.Rejected("WORKER_REQUEST_REJECTED",
                    "Worker request did not satisfy the local protocol contract");
        } catch (IOException failure) {
            return new ComponentExecutionResult.Failed(
                    "Worker transport failed; automatic retry suppressed", false);
        } catch (RuntimeException failure) {
            return new ComponentExecutionResult.Failed(
                    "Worker result could not be mapped: " + failure.getClass().getSimpleName(), false);
        }
    }

    String componentId() {
        return binding.componentId();
    }

    Health health() {
        boolean alive = session.isAlive();
        WorkerProcessSessionState state = session.state();
        if (!alive && (state == WorkerProcessSessionState.READY
                || state == WorkerProcessSessionState.STARTING)) {
            session.markUnhealthy();
            state = session.state();
        }
        if (!alive && state == WorkerProcessSessionState.UNHEALTHY) {
            publishUnhealthy("PROCESS_EXITED");
        }
        return new Health(state.name(), alive, alive && state == WorkerProcessSessionState.READY);
    }

    private void publishUnhealthy(String code) {
        if (unhealthyEventPublished.compareAndSet(false, true)) {
            events.publish(RuntimeLifecycleEvent.Type.COMPONENT_UNHEALTHY, binding.componentId(),
                    session.state().name(), code);
        }
    }

    record Health(String state, boolean processAlive, boolean healthy) {
    }

    /** Performs protocol-level DRAIN/DRAINED before bounded process cleanup. */
    public WorkerProcessDrainResult drain() throws IOException, InterruptedException {
        events.publish(RuntimeLifecycleEvent.Type.COMPONENT_DRAINING, binding.componentId(),
                session.state().name(), null);
        WorkerProcessDrainResult result = new WorkerProcessDrainCoordinator().drain(session, session.drainTimeout());
        if (!result.drained()) {
            publishUnhealthy("DRAIN_FAILED");
        }
        if (!session.isAlive()) {
            publishClosed();
        }
        return result;
    }

    /** Closes the worker process without a protocol drain request. */
    @Override
    public void close() throws IOException {
        try {
            session.close();
        } finally {
            if (!session.isAlive()) {
                publishClosed();
            }
        }
    }

    private void publishClosed() {
        if (closedEventPublished.compareAndSet(false, true)) {
            events.publish(RuntimeLifecycleEvent.Type.COMPONENT_CLOSED, binding.componentId(),
                    session.state().name(), null);
        }
    }
}
