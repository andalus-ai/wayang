package tech.kayys.wayang.publish;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Evidence-based compatibility of agent-to-agent delegation for a generated release.
 *
 * <p>This describes the generated artifact selected by {@link ReleaseOptions}; it does not describe
 * the server's ReferenceRunEngine or an alternative AgentInvoker such as the proposed Andalus adapter.
 */
public final class AgentDelegationCompatibility {

    public enum Status {
        SUPPORTED, UNVERIFIED, UNSUPPORTED
    }

    public record Assessment(Status status, String target, String engine, String runtimePath, String reason, String evidence) {

        public Map<String, Object> toDocument() {
            Map<String, Object> document = new LinkedHashMap<>();
            document.put("status", status.name());
            document.put("target", target);
            if (engine != null) {\n                document.put("engine", engine);\n            }
            document.put("runtimePath", runtimePath);
            document.put("reason", reason);
            document.put("evidence", evidence);
            return java.util.Collections.unmodifiableMap(document);
        }

        public String releaseNote() {
            return "Agent delegation compatibility: " + status.name() + " for " + target
                    + (engine == null ? "" : "/" + engine) + ". " + reason + " Evidence: " + evidence;
        }
    }

    private AgentDelegationCompatibility() {
    }

    /**
     * Resolves compatibility for the selected generated-release target. The SERVICE target here is
     * the generated HTTP application backed by wayang-embed, not the server's ReferenceRunEngine.
     */
    public static Assessment forRelease(ReleaseOptions options) {
        Objects.requireNonNull(options, "options");
        return switch (options.target()) {
            case STANDALONE -> new Assessment(Status.SUPPORTED, options.target().name(), null,
                    "wayang-embed/EmbeddedRuntime",
                    "The generated standalone release uses the embedded runtime's agent tool loop.",
                    "SubAgentsReleaseTest exercises parent-to-child calls through EmbeddedRuntime; the generated SERVICE artifact is exercised end-to-end by GeneratedReleaseRunsTest using the same runtime path.");
            case SERVICE -> new Assessment(Status.SUPPORTED, options.target().name(), null,
                    "wayang-embed/EmbeddedRuntime",
                    "The generated HTTP service uses the embedded runtime's agent tool loop; this is not the server ReferenceRunEngine.",
                    "GeneratedReleaseRunsTest starts a generated SERVICE artifact and verifies a parent agent calling a child through the HTTP service.");
            case GAMELAN -> new Assessment(Status.UNVERIFIED, options.target().name(), options.engine().name(),
                    "wayang-gamelan-worker/ReleaseComponents",
                    "The worker-side connector and guard are implemented, but the generated Gamelan release has not been verified against its target deployment.",
                    "ReleaseComponentsSubAgentsTest exercises worker wiring and parent-to-child calls with a scripted model; no generated worker has yet been verified against a live Gamelan server.");
        };
    }
}
