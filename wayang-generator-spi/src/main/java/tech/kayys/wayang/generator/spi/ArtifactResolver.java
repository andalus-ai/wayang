package tech.kayys.wayang.generator.spi;

import java.io.IOException;
import java.io.InputStream;

/** Opens verified, read-only dependency artifacts; implementations enforce size and digest checks. */
@FunctionalInterface
public interface ArtifactResolver {
    InputStream open(ArtifactDescriptor artifact) throws IOException;
}
