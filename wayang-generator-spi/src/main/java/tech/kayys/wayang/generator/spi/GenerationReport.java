package tech.kayys.wayang.generator.spi;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Outputs actually emitted by the provider, with host-issued receipts and bounded diagnostics. */
public record GenerationReport(List<OutputReceipt> outputs, List<Diagnostic> diagnostics) {
    public GenerationReport {
        outputs = List.copyOf(Objects.requireNonNull(outputs, "outputs"));
        diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        var paths = new HashSet<String>();
        for (OutputReceipt output : outputs) {
            if (!paths.add(output.relativePath())) {
                throw new IllegalArgumentException("Duplicate output receipt path: " + output.relativePath());
            }
        }
    }
}
