package tech.kayys.wayang.generator.spi;

import java.util.List;
import java.util.Objects;

/** Result of checking whether a provider can handle the requested model and target. */
public record SupportReport(boolean supported, List<Diagnostic> diagnostics) {
    public SupportReport {
        diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        if (supported && diagnostics.stream().anyMatch(d -> d.severity() == Diagnostic.Severity.ERROR)) {
            throw new IllegalArgumentException("A supported report cannot contain error diagnostics");
        }
    }
}
