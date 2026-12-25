package tech.kayys.wayang.rest.management;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.Role;
import tech.kayys.wayang.api.project.WorkspaceService;

/**
 * Applies a verified Console bundle by importing its {@code workspace.json} (a Wayang workspace
 * bundle) into the configured project through the existing {@link WorkspaceService}. No new
 * engine: definitions, triggers and settings go through the same validated import as Studio.
 *
 * <p>Order: dry run must be clean, a snapshot of the project is exported, the real import runs
 * (overwrite, publish), and a failure restores the snapshot best-effort. Secret values never
 * travel; {@code ${secret:NAME}} references must already exist on this host.</p>
 */
public final class WorkspaceDeploymentInstaller implements DeploymentInstaller {
    public static final String WORKSPACE_ENTRY = "workspace.json";
    static final int MAX_WORKSPACE_BYTES = WorkspaceService.MAX_CHARS;
    private static final ObjectMapper JSON = new ObjectMapper();

    /** The slice of WorkspaceService used here (a final class), so it can be faked in tests. */
    public interface Port {
        WorkspaceService.Report importBundle(Principal p, Map<String, Object> bundle, WorkspaceService.Options o);

        Map<String, Object> export(Principal p, String projectId);
    }

    public static Port port(WorkspaceService s) {
        return new Port() {
            public WorkspaceService.Report importBundle(Principal p, Map<String, Object> b, WorkspaceService.Options o) {
                return s.importBundle(p, b, o);
            }

            public Map<String, Object> export(Principal p, String projectId) {
                return s.export(p, projectId, false);
            }
        };
    }

    private final Port workspace;
    private final String tenantId;
    private final String projectId;
    private final String runtimeVersion;
    private final Set<String> capabilities;
    private final boolean triggers;

    /** @param capabilities entries {@code componentId:capability} this host provides (version is not enforced) */
    public WorkspaceDeploymentInstaller(Port workspace, String tenantId, String projectId, String runtimeVersion,
            Set<String> capabilities, boolean triggers) {
        this.workspace = workspace;
        this.tenantId = tenantId;
        this.projectId = projectId;
        this.runtimeVersion = runtimeVersion;
        this.capabilities = Set.copyOf(capabilities);
        this.triggers = triggers;
    }

    @Override
    public String runtimeVersion() {
        return runtimeVersion;
    }

    @Override
    public boolean provides(String componentId, String capability, String minimumVersion) {
        return componentId != null && capability != null && capabilities.contains(componentId + ":" + capability);
    }

    @Override
    public String apply(Plan plan, Path verifiedBundle) throws Exception {
        Map<String, Object> bundle = readWorkspace(verifiedBundle);
        Principal p = new Principal(tenantId, "wayang-runtime-deployer", Set.of(Role.ADMIN));

        var dry = workspace.importBundle(p, bundle, options(true));
        if (!dry.ok()) {
            throw new IllegalStateException("Workspace dry run rejected the bundle (" + dry.problems().size() + " problems)");
        }
        Map<String, Object> snapshot = null;
        try {
            snapshot = workspace.export(p, projectId);
        } catch (RuntimeException noProjectYet) {
            // first deployment: nothing to restore
        }
        try {
            var real = workspace.importBundle(p, bundle, options(false));
            if (!real.ok()) throw new IllegalStateException("Workspace import failed (" + real.problems().size() + " problems)");
        } catch (RuntimeException | Error failure) {
            if (snapshot != null) {
                try {
                    workspace.importBundle(p, snapshot, options(false));
                } catch (RuntimeException restoreFailed) {
                    failure.addSuppressed(restoreFailed);
                }
            }
            throw failure;
        }
        return plan.artifactDigest();
    }

    private WorkspaceService.Options options(boolean dryRun) {
        // The Console publisher signature was already verified; Wayang's own HMAC is not expected on CI-built bundles.
        return new WorkspaceService.Options(dryRun, "overwrite", projectId, true, triggers, true, false, true);
    }

    static Map<String, Object> readWorkspace(Path bundle) throws IOException {
        try (InputStream in = Files.newInputStream(bundle); ZipInputStream zip = new ZipInputStream(in)) {
            int n = 0;
            for (ZipEntry e; (e = zip.getNextEntry()) != null;) {
                if (++n > 10_000) break;
                if (!WORKSPACE_ENTRY.equals(e.getName())) continue;
                var out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int r; (r = zip.read(buf)) != -1;) {
                    if (out.size() + r > MAX_WORKSPACE_BYTES) throw new IOException("workspace.json is too large");
                    out.write(buf, 0, r);
                }
                return JSON.readValue(out.toByteArray(), new TypeReference<Map<String, Object>>() {});
            }
        }
        throw new IOException("Bundle has no " + WORKSPACE_ENTRY);
    }
}
