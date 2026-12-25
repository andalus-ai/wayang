package tech.kayys.wayang.runtime;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import tech.kayys.wayang.runtime.json.Json;

/**
 * {@link WaitContexts} in one file ({@code wait-contexts.json}) next to the wait registry, written the same way (temporary file, fsync,
 * atomic rename, owner-only). For one process on one machine, like {@link FileWaitRegistry}.
 *
 * <p>
 * The file holds the variables of every waiting node, so it is as sensitive as the run state beside it, and it never appears in an error
 * message. One context is limited to {@value #MAX_CONTEXT_CHARS} characters of JSON and at most {@value #DEFAULT_MAX} are kept: a node
 * whose variables do not fit is refused when it starts waiting, not silently truncated. Numbers come back as {@code Integer},
 * {@code Long} or {@code Double}, like the engine's own JSON.
 */
public final class FileWaitContexts implements WaitContexts {

    static final int VERSION = 1;
    static final int DEFAULT_MAX = 10_000;
    static final int MAX_CONTEXT_CHARS = 1_000_000;
    private static final String FILE = "wait-contexts.json";

    private final Path file;
    private final int max;
    private final Map<String, Context> byToken = new LinkedHashMap<>();

    /** A file-backed store in {@code dir}, or an in-memory one when no directory is given. */
    public static WaitContexts forDir(String dir) {
        return dir == null || dir.isBlank() ? new InMemory() : new FileWaitContexts(Path.of(dir));
    }

    public FileWaitContexts(Path dir) {
        this(dir, DEFAULT_MAX);
    }

    FileWaitContexts(Path dir, int max) {
        if (max < 1) {
            throw new IllegalArgumentException("max must be positive");
        }
        this.max = max;
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create the wait context directory " + dir, e);
        }
        this.file = dir.resolve(FILE);
        load();
    }

    @Override
    public synchronized void put(String token, Context context) {
        if (Json.write(toMap(token, context)).length() > MAX_CONTEXT_CHARS) {
            throw new IllegalStateException("The node's variables are too large to keep while it waits");
        }
        Context before = byToken.get(token);
        if (before == null && byToken.size() >= max) {
            throw new IllegalStateException("Too many nodes are waiting (limit " + max + ")");
        }
        byToken.put(token, context);
        try {
            persist();
        } catch (RuntimeException e) {
            restore(token, before);
            throw e;
        }
    }

    @Override
    public synchronized Optional<Context> find(String token) {
        return Optional.ofNullable(byToken.get(token));
    }

    @Override
    public synchronized void remove(String token) {
        Context before = byToken.remove(token);
        if (before == null) {
            return;
        }
        try {
            persist();
        } catch (RuntimeException e) {
            restore(token, before);
            throw e;
        }
    }

    @Override
    public synchronized List<String> expiredTokens(long nowMillis) {
        List<String> due = new ArrayList<>();
        byToken.forEach((token, c) -> {
            if (c.expiresAtMillis() != null && c.expiresAtMillis() <= nowMillis) {
                due.add(token);
            }
        });
        return due;
    }

    public synchronized int size() {
        return byToken.size();
    }

    private void restore(String token, Context before) {
        if (before == null) {
            byToken.remove(token);
        } else {
            byToken.put(token, before);
        }
    }

    private static Map<String, Object> toMap(String token, Context c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("token", token);
        m.put("nodeId", c.nodeId());
        m.put("attempt", c.attempt());
        m.put("nodeConfiguration", c.nodeConfiguration());
        m.put("vars", c.vars());
        if (c.expiresAtMillis() != null) {
            m.put("expiresAtMillis", c.expiresAtMillis()); // absent for a wait with no limit, and in files written before limits existed
        }
        return m;
    }

    private void persist() {
        List<Object> contexts = new ArrayList<>();
        byToken.forEach((token, c) -> contexts.add(toMap(token, c)));
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("version", VERSION);
        doc.put("contexts", contexts);
        try {
            AtomicJsonFile.write(file, doc);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot save the wait contexts " + file, e); // names the file, never its content
        }
    }

    @SuppressWarnings("unchecked")
    private void load() {
        String problem = "Cannot read the wait contexts " + file + ": move it away to start with no waiting nodes, or restore it";
        try {
            Object parsed = AtomicJsonFile.read(file);
            if (parsed == null) {
                return;
            }
            if (!(parsed instanceof Map<?, ?> doc)) {
                throw new IllegalStateException(problem);
            }
            if (!(doc.get("version") instanceof Number n) || n.intValue() != VERSION) {
                throw new IllegalStateException("The wait contexts " + file + " have a version this release does not know"
                        + " (expected " + VERSION + "); they were written by a different release");
            }
            for (Object o : (List<Object>) doc.get("contexts")) {
                Map<String, Object> m = (Map<String, Object>) o;
                byToken.put((String) m.get("token"), new Context((String) m.get("nodeId"), ((Number) m.get("attempt")).intValue(),
                        (Map<String, Object>) normalize(m.get("nodeConfiguration")), (Map<String, Object>) normalize(m.get("vars")),
                        m.get("expiresAtMillis") instanceof Number e ? e.longValue() : null));
            }
        } catch (IllegalStateException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            byToken.clear();
            throw new IllegalStateException(problem); // no cause and no parser message: either could quote the file
        }
    }

    /** Numbers read back as BigDecimal become Integer, Long or Double, as the engine's own JSON delivers them. */
    @SuppressWarnings("unchecked")
    static Object normalize(Object v) {
        if (v instanceof BigDecimal d) {
            try {
                long l = d.longValueExact();
                return l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE ? (Object) (int) l : (Object) l;
            } catch (ArithmeticException notIntegral) {
                return d.doubleValue();
            }
        }
        if (v instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            ((Map<String, Object>) m).forEach((k, x) -> out.put(k, normalize(x)));
            return out;
        }
        if (v instanceof List<?> l) {
            List<Object> out = new ArrayList<>(l.size());
            for (Object x : l) {
                out.add(normalize(x));
            }
            return out;
        }
        return v;
    }
}
