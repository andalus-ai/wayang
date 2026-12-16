package tech.kayys.wayang.generator.spi;

import java.util.Objects;

/** Read-only host capabilities exposed during provider validation. */
public record ValidationContext(ArtifactResolver artifacts, OutputReader outputs, CancellationToken cancellation) {
    public ValidationContext {
        Objects.requireNonNull(artifacts, "artifacts");
        Objects.requireNonNull(outputs, "outputs");
        Objects.requireNonNull(cancellation, "cancellation");
    }
}
