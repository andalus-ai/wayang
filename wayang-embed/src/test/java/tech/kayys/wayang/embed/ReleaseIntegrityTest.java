package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.runtime.json.Json;

class ReleaseIntegrityTest {
    @Test void verifiesManifestAndAllPackagedIntegrityInputs() {
        Map<String, byte[]> resources = resources();
        assertDoesNotThrow(() -> ReleaseIntegrity.verify(loader(resources)));
    }
    @Test void rejectsChangedLock() {
        Map<String, byte[]> resources = resources();
        resources.put("wayang/component-lock.json", lock("f".repeat(64), "component").getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalStateException.class, () -> ReleaseIntegrity.verify(loader(resources)));
    }
    @Test void rejectsMissingIntegrityResource() {
        Map<String, byte[]> resources = resources();
        resources.remove("wayang/project-dependency-graph.json");
        assertThrows(IllegalStateException.class, () -> ReleaseIntegrity.verify(loader(resources)));
    }
    private static Map<String, byte[]> resources() {
        String workspace="1".repeat(64), component="2".repeat(64), graph="3".repeat(64), artifact="4".repeat(64);
        Map<String, byte[]> r=new LinkedHashMap<>();
        r.put("wayang/bundle.json", ("{\"format\":\"wayang.workspace\",\"integrity\":{\"sha256\":\""+workspace+"\"}}").getBytes(StandardCharsets.UTF_8));
        r.put("wayang/component-lock.json", lock(component,"component").getBytes(StandardCharsets.UTF_8));
        r.put("wayang/project-dependency-graph.json", lock(graph,"graph").getBytes(StandardCharsets.UTF_8));
        r.put("wayang/artifact-lock.json", lock(artifact,"artifact").getBytes(StandardCharsets.UTF_8));
        Map<String,Object> fileDigests=new TreeMap<>(); r.forEach((k,v)->fileDigests.put(k,sha(v)));
        Map<String,Object> m=new LinkedHashMap<>(); m.put("format","wayang.release-manifest"); m.put("formatVersion",1);
        m.put("source",Map.of("workspaceSha256",workspace));
        m.put("locks",Map.of("componentLockSha256",component,"projectDependencyGraphSha256",graph,"artifactLockSha256",artifact));
        m.put("files",fileDigests); m.put("sha256",sha(Json.write(canonical(m)).getBytes(StandardCharsets.UTF_8)));
        r.put("wayang/release-manifest.json",Json.write(canonical(m)).getBytes(StandardCharsets.UTF_8)); return r;
    }
    private static String lock(String digest,String name) { return "{\"format\":\""+name+"\",\"sha256\":\""+digest+"\"}"; }
    private static ClassLoader loader(Map<String,byte[]> r) { return new ClassLoader(ReleaseIntegrityTest.class.getClassLoader()) {
        @Override public java.io.InputStream getResourceAsStream(String name) {
            byte[] bytes=r.get(name); return bytes==null?super.getResourceAsStream(name):new java.io.ByteArrayInputStream(bytes);
        }
    }; }
    private static Object canonical(Object v) {
        if(v instanceof Map<?,?> m){Map<String,Object>s=new TreeMap<>();m.forEach((k,x)->s.put(String.valueOf(k),canonical(x)));return s;}
        if(v instanceof java.util.List<?> l)return l.stream().map(ReleaseIntegrityTest::canonical).toList(); return v;
    }
    private static String sha(byte[] b){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}catch(Exception e){throw new IllegalStateException(e);}}
}