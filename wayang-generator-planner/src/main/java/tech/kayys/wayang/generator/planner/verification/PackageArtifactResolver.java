package tech.kayys.wayang.generator.planner.verification;

import java.io.IOException;

/** Resolves exact coordinates using host-configured repositories, not lock-supplied URLs. */
@FunctionalInterface
public interface PackageArtifactResolver {
    ResolvedPackageArtifact resolve(PackageCoordinate coordinate) throws IOException;
}
