package tech.kayys.wayang.publish;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tech.kayys.wayang.embed.ReleaseBundle;
import tech.kayys.wayang.embed.ReleaseSecrets;

/**
 * What the release templates read: plain strings, numbers, booleans (the flags a manifest line can test) and lists of maps. Everything here is
 * validated by {@link ReleaseOptions} or derived from the bundle; text that comes from the bundle (a config value) is data, never template.
 */
final class ReleaseModel {

    private ReleaseModel() {
    }

    static Map<String, Object> of(ReleaseOptions o, ReleaseBundle b, List<String> secrets) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("artifactId", o.artifactId());
        m.put("groupId", o.groupId());
        m.put("version", o.version());
        m.put("port", o.port());
        m.put("profile", o.profile());
        m.put("packageName", o.packageName());
        m.put("packagePath", o.packageName().replace('.', '/'));
        boolean gamelan = o.target() == ReleaseOptions.Target.GAMELAN;
        m.put("gamelan", gamelan);
        m.put("service", o.target() == ReleaseOptions.Target.SERVICE);
        m.put("standalone", o.target() == ReleaseOptions.Target.STANDALONE);
        m.put("http", o.target() != ReleaseOptions.Target.STANDALONE); // serves the HTTP API
        m.put("hasTriggers", !b.triggers().isEmpty());
        List<Map<String, Object>> secretList = new ArrayList<>();
        for (String s : secrets) {
            secretList.add(Map.of("env", ReleaseSecrets.envName("WAYANG_SECRET_", s)));
        }
        m.put("secrets", secretList);
        List<Map<String, Object>> configList = new ArrayList<>();
        for (String k : b.requiredConfig()) {
            String v = b.config().get(k);
            configList.add(Map.of("env", ReleaseSecrets.envName("WAYANG_CONFIG_", k), "value", v == null ? "" : v));
        }
        m.put("configs", configList);
        return m;
    }
}
