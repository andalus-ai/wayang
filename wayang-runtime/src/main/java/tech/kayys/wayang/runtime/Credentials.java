package tech.kayys.wayang.runtime;

import java.util.Map;
import java.util.regex.Pattern;

/** Finds literal credentials in a config tree: a value under a credential-looking key that is not a {@code ${secret:..}} reference. */
final class Credentials {

    private static final Pattern REF = Pattern.compile("\\$\\{(secret|config):[A-Za-z0-9_.-]{1,100}\\}");
    private static final Pattern KEY = Pattern.compile(
            "(?i)(.*(secret|password|passwd|apikey|api_key|authorization|credential|cookie).*|.*tokens?)");
    private static final Pattern COUNTER = Pattern.compile("(?i)((max|min|num).*|.*(count|limit|size))");

    private Credentials() {
    }

    /** The path of the first literal credential, or null. */
    static String literalIn(Object node) {
        return walk("", node, null);
    }

    private static String walk(String path, Object v, String key) {
        if (v instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                String k = String.valueOf(e.getKey());
                if (k.equals("parameters")) {
                    continue; // a schema describes values, it holds none
                }
                String hit = walk(path.isEmpty() ? k : path + "." + k, e.getValue(), k);
                if (hit != null) {
                    return hit;
                }
            }
        } else if (v instanceof Iterable<?> it) {
            int i = 0;
            for (Object x : it) {
                String hit = walk(path + "[" + i++ + "]", x, key);
                if (hit != null) {
                    return hit;
                }
            }
        } else if (v instanceof String s && key != null && !s.isEmpty() && KEY.matcher(key).matches() && !COUNTER.matcher(key).matches()) {
            String rest = REF.matcher(s).replaceAll("").strip().toLowerCase();
            boolean refOnly = REF.matcher(s).find() && (rest.isEmpty() || rest.equals("bearer") || rest.equals("basic"));
            if (!refOnly) {
                return path;
            }
        }
        return null;
    }
}
