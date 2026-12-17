package tech.kayys.wayang.generator.planner.lock;

/** Identity and content digest of the immutable canonical model snapshot used for generation. */
public record ModelSnapshot(String apiVersion, String snapshotDigest) {
    public ModelSnapshot {
        LockedProvider.require(apiVersion, "apiVersion");
        LockedProvider.digest(snapshotDigest, "snapshotDigest");
    }
}
