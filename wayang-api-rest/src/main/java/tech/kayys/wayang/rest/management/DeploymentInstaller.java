package tech.kayys.wayang.rest.management;

import java.nio.file.Path;

/**
 * Host-owned installation boundary for Console deployments. Wayang verifies the bundle
 * (digest, publisher signature, manifest digest, compatibility) before calling this; the
 * implementation decides what "apply" means on this host and how it rolls back.
 */
public interface DeploymentInstaller {
    /** Runtime version used for {@code minimumRuntimeVersion} checks. */
    String runtimeVersion();

    /** True when this runtime provides the capability at the given minimum version. */
    boolean provides(String componentId, String capability, String minimumVersion);

    /**
     * Applies a verified bundle. Must be atomic or roll back on failure, and return the
     * {@code sha256:<64 hex>} digest of the artifact that is actually installed.
     */
    String apply(Plan plan, Path verifiedBundle) throws Exception;

    record Plan(String deploymentId, String workflowId, String workflowVersion,
            String artifactDigest, String manifestDigest, byte[] manifest) {}
}
