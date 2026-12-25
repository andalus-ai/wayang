package tech.kayys.wayang.rest;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.time.Instant;
import java.security.MessageDigest;
import javax.sql.DataSource;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import tech.kayys.wayang.api.project.ReleaseService;
import tech.kayys.wayang.api.project.ReleaseSigner;
import tech.kayys.wayang.api.WayangApi;
import tech.kayys.wayang.agent.AgentPackageTrustStore;
import tech.kayys.wayang.store.jdbc.JdbcAgentPackageArtifactCatalog;
import tech.kayys.wayang.store.jdbc.JdbcInstalledAgentStore;
import tech.kayys.wayang.store.jdbc.JdbcReleaseRecordStore;

/** Release generation (the second phase: from a designed project to a standalone or service project). {@code wayang.release.wayang-version} is the Wayang version the generated pom depends on. */
@ApplicationScoped
public class ReleaseConfig {

    @ConfigProperty(name = "wayang.release.wayang-version", defaultValue = "0.0.1")
    String wayangVersion;

    /** Local content-addressed archive directory; override with a persistent volume path in production. */
    @ConfigProperty(name = "wayang.release.archive-directory", defaultValue = "./data/wayang/releases")
    String archiveDirectory;
    @ConfigProperty(name = "wayang.release.archive-max-bytes", defaultValue = "268435456")
    long archiveMaxBytes;
    /** Separate quarantine directory; keep it on the same filesystem as archiveDirectory for hard-link moves. */
    @ConfigProperty(name = "wayang.release.archive-quarantine-directory", defaultValue = "./data/wayang/releases-quarantine")
    String archiveQuarantineDirectory;
    /** Minimum post-retirement retention before an operator may release a release-owner archive reference. */
    @ConfigProperty(name = "wayang.release.archive-owner-minimum-retention-days", defaultValue = "30")
    long archiveOwnerMinimumRetentionDays;

    /** Ed25519 release signing: PKCS#8 private key and X.509 public key files (PEM or base64). Files only, never inline in configuration. */
    @ConfigProperty(name = "wayang.release.signing-private-key-file")
    Optional<String> privateKeyFile;
    @ConfigProperty(name = "wayang.release.signing-public-key-file")
    Optional<String> publicKeyFile;

    @Inject
    WayangApi api;
    @Inject
    WorkspaceConfig workspace;
    @Inject
    Instance<DataSource> dataSources;
    /** Optional operator-provided trust configuration; no implicit trust is created by this server. */
    @Inject
    Instance<AgentPackageTrustStore> packageTrustStores;

    private volatile ReleaseService service;

    public synchronized ReleaseService service() {
        if (service == null) {
            service = new ReleaseService(workspace.service(), api, wayangVersion);
            if (dataSources.isResolvable()) {
                DataSource dataSource = dataSources.get();
                service.withReleaseRecordStore(new JdbcReleaseRecordStore(dataSource));
                service.withReleaseArchiveStore(new FileSystemReleaseArchiveStore(Path.of(archiveDirectory), archiveMaxBytes));
                if (packageTrustStores.isResolvable()) {
                    AgentPackageTrustStore trustStore = packageTrustStores.get();
                    service.withAgentPackageDependencyResolution(
                            new JdbcInstalledAgentStore(dataSource),
                            new JdbcAgentPackageArtifactCatalog(dataSource),
                            installed -> currentlyTrusted(installed, trustStore));
                }
            }
            if (privateKeyFile.isPresent() != publicKeyFile.isPresent()) {
                throw new IllegalStateException("Set both wayang.release.signing-private-key-file and wayang.release.signing-public-key-file, or neither");
            }
            if (privateKeyFile.isPresent()) {
                try {
                    service.withSigner(new ReleaseSigner(Files.readString(Path.of(privateKeyFile.get())), Files.readString(Path.of(publicKeyFile.get()))));
                } catch (java.io.IOException e) {
                    throw new IllegalStateException("Cannot read the release signing key files");
                }
            }
        }
        return service;
    }

    private static boolean currentlyTrusted(tech.kayys.wayang.agent.InstalledAgent installed,
            AgentPackageTrustStore trustStore) {
        var receipt = installed.verification();
        if (receipt == null) return false;
        var key = trustStore.find(receipt.publisher(), receipt.keyId()).orElse(null);
        if (key == null || !key.validAt(Instant.now()) || !key.permits(installed.lock().packageId())) return false;
        try {
            String fingerprint = java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(key.publicKey().getEncoded()));
            return MessageDigest.isEqual(fingerprint.getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                    receipt.signingKeyFingerprint().getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
