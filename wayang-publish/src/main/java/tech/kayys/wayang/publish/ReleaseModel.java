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

    /** What the generator worked out about the release, for the README: nothing here is read from a template's own logic. */
    record Facts(List<String> processes, List<String> components, List<String> artifacts, java.util.Collection<String> connectors, boolean agents,
            List<String> notes, List<String> extraDependencies) {
    }

    /**
     * A list for a template to loop over, each item with {@code sep} (", " except after the last) so that a comma-separated inline list needs no
     * logic in the template.
     */
    private static List<Map<String, Object>> items(String key, java.util.Collection<String> values) {
        List<Map<String, Object>> out = new ArrayList<>();
        int i = 0;
        for (String v : values) {
            out.add(Map.of(key, v, "sep", ++i < values.size() ? ", " : ""));
        }
        return out;
    }

    static Map<String, Object> of(ReleaseOptions o, ReleaseBundle b, List<String> secrets, Facts facts) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", Publisher.safe(b.name()));
        m.put("bundleSha", b.sha256().isEmpty() ? "n/a" : b.sha256());
        m.put("target", o.target().name());
        m.put("artifactId", o.artifactId());
        m.put("groupId", o.groupId());
        m.put("version", o.version());
        m.put("wayangVersion", o.wayangVersion());
        m.put("gamelanVersion", o.gamelanVersion());
        m.put("quarkusVersion", o.quarkusVersion());
        m.put("port", o.port());
        m.put("profile", o.profile());
        m.put("packageName", o.packageName());
        m.put("packagePath", o.packageName().replace('.', '/'));
        boolean gamelan = o.target() == ReleaseOptions.Target.GAMELAN;
        m.put("gamelan", gamelan);
        m.put("embedded", gamelan && o.engine() == ReleaseOptions.Engine.EMBEDDED); // the Gamelan engine runs inside this release's JVM
        m.put("engine", o.engine().name());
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
        m.put("secretCount", secrets.size());
        m.put("processes", items("id", facts.processes()));
        m.put("hasProcess", !facts.processes().isEmpty());
        m.put("firstProcess", facts.processes().isEmpty() ? "" : facts.processes().get(0));
        m.put("components", items("id", facts.components()));
        m.put("artifacts", items("coordinate", facts.artifacts()));
        m.put("connectors", items("name", facts.connectors()));
        m.put("hasConnectors", !facts.connectors().isEmpty());
        m.put("agents", facts.agents());
        // Wiring.java and Processes.java: which connectors, poll sources and webhook providers are wired is decided here, the template only prints it.
        java.util.Set<String> wired = Publisher.wiredConnectors(b);
        java.util.Set<String> poll = Publisher.pollSourcesOf(b);
        java.util.Set<String> providers = Publisher.providersOf(b);
        boolean network = !facts.connectors().isEmpty() || !poll.isEmpty();
        m.put("wireNetwork", network);
        m.put("wireConnectors", network || !providers.isEmpty());
        m.put("hasPollSources", !poll.isEmpty());
        m.put("hasProviders", !providers.isEmpty());
        m.put("wiredConnectors", items("name", wired));
        m.put("pollSources", items("name", poll));
        m.put("webhookProviders", items("name", providers));
        List<Map<String, Object>> consts = Publisher.processConstants(b);
        m.put("processConsts", consts);
        m.put("hasProcessConsts", !consts.isEmpty());
        m.put("notes", List.copyOf(facts.notes()));
        // The Wayang artifacts the pom depends on besides the runtime itself: the same list the artifact lock is built from.
        List<Map<String, Object>> extra = new ArrayList<>();
        for (String d : facts.extraDependencies()) {
            extra.add(Map.of("artifactId", d));
        }
        m.put("extraDeps", extra);
        return m;
    }
}
