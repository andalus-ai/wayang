package tech.kayys.wayang.generator.spi;

import java.util.Objects;

/** Host capabilities exposed during generation; deliberately contains no project-root Path or secret resolver. */
public record GenerationContext(ArtifactResolver artifacts, OutputSink outputs, CancellationToken cancellation) {
    public GenerationContext {
        Objects.requireNonNull(artifacts, "artifacts");
        Objects.requireNonNull(outputs, "outputs");
        Objects.requireNonNull(cancellation, "cancellation");
    }
}
