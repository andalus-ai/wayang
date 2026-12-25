package tech.kayys.wayang.generator.spi;

import java.util.List;
import java.util.Objects;

public record ValidationReport(boolean valid, List<Diagnostic> diagnostics) {
    public ValidationReport {
        diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        if (valid && diagnostics.stream().anyMatch(d -> d.severity() == Diagnostic.Severity.ERROR)) {
            throw new IllegalArgumentException("A valid report cannot contain error diagnostics");
        }
    }
}
