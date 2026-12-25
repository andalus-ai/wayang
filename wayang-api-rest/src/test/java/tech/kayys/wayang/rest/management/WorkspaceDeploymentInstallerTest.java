package tech.kayys.wayang.rest.management;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.project.WorkspaceService;

class WorkspaceDeploymentInstallerTest {
    @TempDir Path dir;
    List<Boolean> calls = new ArrayList<>();
    boolean dryOk = true, realOk = true, hasProject = true, realThrows;
    String digest = "sha256:" + "a".repeat(64);

    WorkspaceDeploymentInstaller.Port port = new WorkspaceDeploymentInstaller.Port() {
        public WorkspaceService.Report importBundle(Principal p, Map<String, Object> b, WorkspaceService.Options o) {
            calls.add(o.dryRun());
            assertEquals("proj", o.targetProject());
            assertEquals("overwrite", o.onConflict());
            if (!o.dryRun() && realThrows && calls.stream().filter(c -> !c).count() == 1) throw new IllegalStateException("boom");
            boolean ok = o.dryRun() ? dryOk : realOk;
            return new WorkspaceService.Report(o.dryRun(), ok, "proj", List.of(), ok ? List.of() : List.of("bad"), List.of(),
                    List.of(), false, List.of(), List.of(), Map.of());
        }

        public Map<String, Object> export(Principal p, String id) {
            if (!hasProject) throw new IllegalStateException("none");
            return Map.of("format", "wayang.workspace");
        }
    };

    WorkspaceDeploymentInstaller installer() {
        return new WorkspaceDeploymentInstaller(port, "t", "proj", "1.4.0", Set.of("x:y"), false);
    }

    DeploymentInstaller.Plan plan() {
        return new DeploymentInstaller.Plan("d", "w", "1", digest, digest, new byte[0]);
    }

    Path bundle(String entry) throws Exception {
        var out = new ByteArrayOutputStream();
        try (var z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry(entry));
            z.write("{\"format\":\"wayang.workspace\",\"formatVersion\":1}".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        Path f = dir.resolve(entry + ".zip");
        Files.write(f, out.toByteArray());
        return f;
    }

    @Test
    void dryRunThenImportAndReturnsDigest() throws Exception {
        assertEquals(digest, installer().apply(plan(), bundle("workspace.json")));
        assertEquals(List.of(true, false), calls);
    }

    @Test
    void dryRunRejectionAppliesNothing() throws Exception {
        dryOk = false;
        assertThrows(IllegalStateException.class, () -> installer().apply(plan(), bundle("workspace.json")));
        assertEquals(List.of(true), calls);
    }

    @Test
    void failedImportRestoresSnapshotOnlyWhenOneExists() throws Exception {
        realThrows = true;
        assertThrows(IllegalStateException.class, () -> installer().apply(plan(), bundle("workspace.json")));
        assertEquals(List.of(true, false, false), calls); // dry, failed real, restore
        calls.clear();
        hasProject = false;
        assertThrows(IllegalStateException.class, () -> installer().apply(plan(), bundle("workspace.json")));
        assertEquals(List.of(true, false), calls);
    }

    @Test
    void missingWorkspaceEntryAndCapabilities() throws Exception {
        assertThrows(java.io.IOException.class, () -> installer().apply(plan(), bundle("other.json")));
        assertTrue(installer().provides("x", "y", "1"));
        assertFalse(installer().provides("x", "z", "1"));
        assertFalse(installer().provides(null, "y", "1"));
    }
}
