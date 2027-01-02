package tech.kayys.wayang.publish;

import java.util.List;
import java.util.Map;

/**
 * Trusted build-time contribution of Maven artifacts for extension-owned
 * Wayang component contracts. Providers are discovered from the publisher's
 * build classpath; workspace data cannot install or execute providers.
 */
public interface ReleaseArtifactContributionProvider {
    /** Stable provider identity, normally the extension package ID. */
    String providerId();

    /** Component ID to internal Wayang artifact IDs. */
    Map<String, List<String>> componentArtifacts();

    /** Internal Wayang artifact ID to its direct internal Wayang dependencies. */
    Map<String, List<String>> artifactDependencies();

    /**
     * Stable runtime-provider ID to the Wayang artifacts that implement it.
     * Optional for existing contributions; IDs are taken from trusted definition requirements.
     */
    default Map<String, List<String>> runtimeProviderArtifacts() {
        return Map.of();
    }
}
