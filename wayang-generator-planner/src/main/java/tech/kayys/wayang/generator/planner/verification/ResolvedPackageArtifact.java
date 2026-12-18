package tech.kayys.wayang.generator.planner.verification;

import java.io.IOException;
import java.io.InputStream;

/** A resolver-owned stream and the repository metadata returned for one exact coordinate. */
public interface ResolvedPackageArtifact extends AutoCloseable {
    PackageCoordinate coordinate();

    /** Logical configured repository ID, never a URL or credential. */
    String repositoryId();

    /** Bounded by the verifier while streaming; implementations must not pre-buffer unbounded content. */
    InputStream content() throws IOException;

    /** Closes the content stream and any resolver-owned artifact resources. */
    @Override
    void close() throws IOException;
}
