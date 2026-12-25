package tech.kayys.wayang.generator.host.protocol;

import tech.kayys.wayang.generator.spi.PlannedOutput;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Immutable exact-path output authorization derived from the host's deterministic plan. */
public final class AuthorizedOutputCatalog {
    private final Map<String, PlannedOutput> outputs;

    public AuthorizedOutputCatalog(Collection<PlannedOutput> plannedOutputs) {
        Objects.requireNonNull(plannedOutputs, "plannedOutputs");
        Map<String, PlannedOutput> copy = new LinkedHashMap<>();
        Map<String, String> folded = new LinkedHashMap<>();
        for (PlannedOutput output : plannedOutputs) {
            Objects.requireNonNull(output, "planned output");
            if (copy.putIfAbsent(output.relativePath(), output) != null) {
                throw new IllegalArgumentException("Duplicate planned output path");
            }
            String prior = folded.putIfAbsent(output.relativePath().toLowerCase(java.util.Locale.ROOT), output.relativePath());
            if (prior != null) throw new IllegalArgumentException("Case-insensitive planned output collision");
        }
        this.outputs = Map.copyOf(copy);
    }

    public PlannedOutput resolve(WorkerPayloadCodec.OutputBegin declaration) {
        return WorkerPayloadCodec.resolveOutput(declaration, outputs);
    }

    /** Resolves and opens a transfer without allowing worker-controlled paths into the sink. */
    public void begin(BoundedOutputTransferReceiver receiver, java.util.UUID transferId,
                      WorkerPayloadCodec.OutputBegin declaration) {
        Objects.requireNonNull(receiver, "receiver");
        receiver.begin(transferId, resolve(declaration));
    }

    public int size() {
        return outputs.size();
    }
}
