package tech.kayys.wayang.agent;

import java.time.Instant;
import java.util.List;

/** Bounded read-only source of digest lifecycle rows that may be eligible for GC. */
public interface AgentPackageArtifactGcCandidateSource {
    List<AgentPackageArtifactCatalog.DigestLifecycle> findCandidates(Instant eligibleBefore, int limit);
}
