package tech.kayys.wayang.adapter.worker.process;

import java.io.IOException;
import java.util.Collection;
import java.util.Objects;

import tech.kayys.wayang.runtime.ComponentRuntimeAssembly;
import tech.kayys.wayang.runtime.Extensions;
import tech.kayys.wayang.runtime.Profile;

/**
 * Opt-in runtime bootstrap that connects configured worker processes to the
 * standard Wayang component assembly and retains their lifecycle owner.
 */
public final class WorkerProcessRuntimeBootstrap {
    private WorkerProcessRuntimeBootstrap() {
    }

    /** Loads profile-enabled extensions, starts workers, validates the catalog, then returns the ready runtime. */
    public static ComponentRuntimeAssembly.RuntimeComponents activate(
            Profile profile,
            ClassLoader classLoader,
            Collection<String> requestedComponentIds,
            Collection<WorkerProcessExecutorDefinition> workerDefinitions)
            throws IOException, InterruptedException {
        Objects.requireNonNull(classLoader, "classLoader");
        return activate(profile, Extensions.load(classLoader, profile),
                requestedComponentIds, workerDefinitions);
    }

    /**
     * Activates from an already loaded extension set.
     *
     * <p>Worker processes are fully handshaken before the catalog is resolved.
     * If component closure or catalog validation fails, the runtime assembly
     * closes the manager before propagating the failure.</p>
     */
    public static ComponentRuntimeAssembly.RuntimeComponents activate(
            Profile profile,
            Extensions extensions,
            Collection<String> requestedComponentIds,
            Collection<WorkerProcessExecutorDefinition> workerDefinitions)
            throws IOException, InterruptedException {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(extensions, "extensions");
        Objects.requireNonNull(requestedComponentIds, "requestedComponentIds");
        Objects.requireNonNull(workerDefinitions, "workerDefinitions");

        WorkerProcessExecutorManager manager = WorkerProcessExecutorManager.start(workerDefinitions);
        return ComponentRuntimeAssembly.activate(profile, extensions, requestedComponentIds,
                manager.componentExecutorBindings(), java.util.List.of(manager));
    }
}
