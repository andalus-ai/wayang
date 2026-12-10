package tech.kayys.wayang.embed;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import tech.kayys.wayang.runtime.json.Json;

/** Verifies the generated release provenance envelope before runtime components are initialized. */
public final class ReleaseIntegrity {
    private static final Set<String> REQUIRED_FILES = Set.of("wayang/bundle.json", "wayang/component-lock.json",
            "wayang/project-dependency-graph.json", "wayang/artifact-lock.json");
    private ReleaseIntegrity() {}

    public static void verify(ClassLoader loader) {
        if (loader == null) throw new IllegalArgumentException("Release class loader is required");
        byte[] manifestBytes = read(loader, "wayang/release-manifest.json");
        Map<String, Object> manifest = object(Json.read(new String(manifestBytes, StandardCharsets.UTF_8)), "manifest");
        if (!"wayang.release-manifest".equals(manifest.get("format"))
                || !(manifest.get("formatVersion") instanceof Number version)
                || version.intValue() != 1 || version.doubleValue() != 1.0d) {
            throw new IllegalStateException("Unsupported release manifest format");
        }
        String manifestDigest = digest(manifest.get("sha256"), "manifest sha256");
        Map<String, Object> unsigned = new LinkedHashMap<>(manifest);
        unsigned.remove("sha256");
        if (!manifestDigest.equals(sha256(Json.write(canonical(unsigned)).getBytes(StandardCharsets.UTF_8))))
            throw new IllegalStateException("Release manifest SHA-256 verification failed");

        Map<String, Object> files = object(manifest.get("files"), "files");
        if (!files.keySet().equals(REQUIRED_FILES))
            throw new IllegalStateException("Release manifest file inventory is incomplete or unexpected");
        Map<String, byte[]> content = new LinkedHashMap<>();
        for (String name : REQUIRED_FILES) {
            byte[] bytes = read(loader, name);
            content.put(name, bytes);
            if (!digest(files.get(name), "files." + name).equals(sha256(bytes)))
                throw new IllegalStateException("Release resource digest mismatch: " + name);
        }
        Map<String, Object> source = object(manifest.get("source"), "source");
        Map<String, Object> bundle = object(Json.read(new String(content.get("wayang/bundle.json"), StandardCharsets.UTF_8)), "workspace bundle");
        Map<String, Object> workspaceIntegrity = object(bundle.get("integrity"), "workspace integrity");
        if (!digest(source.get("workspaceSha256"), "source.workspaceSha256").equals(workspaceIntegrity.get("sha256")))
            throw new IllegalStateException("Release manifest workspace digest does not match packaged bundle");
        Map<String, Object> locks = object(manifest.get("locks"), "locks");
        verifyLock(content.get("wayang/component-lock.json"), locks.get("componentLockSha256"), "component lock");
        verifyLock(content.get("wayang/project-dependency-graph.json"), locks.get("projectDependencyGraphSha256"), "project dependency graph");
        verifyLock(content.get("wayang/artifact-lock.json"), locks.get("artifactLockSha256"), "artifact lock");
    }

    private static void verifyLock(byte[] bytes, Object expected, String name) {
        Map<String, Object> lock = object(Json.read(new String(bytes, StandardCharsets.UTF_8)), name);
        if (!digest(expected, name + " digest").equals(lock.get("sha256")))
            throw new IllegalStateException("Release manifest " + name + " digest does not match packaged lock");
    }
    private static byte[] read(ClassLoader loader, String name) {
        try (InputStream in = loader.getResourceAsStream(name)) {
            if (in == null) throw new IllegalStateException("Release integrity resource is missing: " + name);
            return in.readAllBytes();
        } catch (IOException e) { throw new IllegalStateException("Cannot read release integrity resource: " + name, e); }
    }
    private static String digest(Object value, String field) {
        if (!(value instanceof String s) || !s.matches("[0-9a-f]{64}"))
            throw new IllegalStateException("Missing or invalid " + field);
        return s;
    }
    private static Map<String, Object> object(Object value, String field) {
        if (!(value instanceof Map<?, ?> map)) throw new IllegalStateException("Release " + field + " must be an object");
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, item) -> {
            if (!(key instanceof String name)) throw new IllegalStateException("Release " + field + " keys must be strings");
            result.put(name, item);
        });
        return result;
    }
    private static Object canonical(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new TreeMap<>();
            map.forEach((key, nested) -> sorted.put(String.valueOf(key), canonical(nested)));
            return sorted;
        }
        if (value instanceof java.util.List<?> list) return list.stream().map(ReleaseIntegrity::canonical).toList();
        return value;
    }
    private static String sha256(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException("SHA-256 is unavailable", e); }
    }
}