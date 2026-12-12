package tech.kayys.wayang.runtime;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import tech.kayys.wayang.runtime.json.Json;

/**
 * A {@link WaitRegistry} that keeps its tickets in one file, so a restarted process finds the same tickets, with the same tokens, and a
 * re-dispatched node re-attaches to its ticket instead of creating a second human task (see {@link #register}).
 *
 * <p>
 * For one process on one machine: a single writer, a local disk, a few thousand pending waits. Every change rewrites the whole file
 * (temporary file, fsync, atomic rename), so a crash leaves either the old or the new file, never half of one. A file that cannot be
 * read, or was written by a newer version, stops the start with a clear message instead of being treated as empty: dropping waits
 * silently would strand the people and timers they stand for. Use {@code JdbcWaitRegistry} when several processes share the waits.
 *
 * <p>
 * The file holds ticket data (a form's fields, a message payload), so it is as sensitive as the run state next to it: it is created
 * readable by its owner only where the file system supports that, and it never appears in an error message.
 */
public final class FileWaitRegistry implements WaitRegistry {

    static final int VERSION = 1;
    static final int DEFAULT_MAX_PENDING = 10_000;
    private static final int MAX_BUFFERED_PER_KEY = 100;
    private static final int MAX_BUFFERED_KEYS = 10_000;
    private static final String FILE = "waits.json";

    private final Path file;
    private final int maxPending;
    private final Map<String, Registered> pending = new LinkedHashMap<>();
    private final Map<String, List<Map<String, Object>>> buffered = new LinkedHashMap<>();

    /** A file registry in {@code dir}, or an in-memory one when no directory is given. */
    public static WaitRegistry forDir(String dir) {
        return dir == null || dir.isBlank() ? new InMemory() : new FileWaitRegistry(Path.of(dir));
    }

    public FileWaitRegistry(Path dir) {
        this(dir, DEFAULT_MAX_PENDING);
    }

    FileWaitRegistry(Path dir, int maxPending) {
        if (maxPending < 1) {
            throw new IllegalArgumentException("maxPending must be positive");
        }
        this.maxPending = maxPending;
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create the wait registry directory " + dir, e);
        }
        this.file = dir.resolve(FILE);
        load();
    }

    @Override
    public synchronized WaitTicket register(String runId, WaitTicket ticket) {
        for (Registered r : pending.values()) {
            if (r.runId().equals(runId) && r.ticket().nodeId().equals(ticket.nodeId())) {
                return r.ticket();
            }
        }
        if (pending.size() >= maxPending) {
            throw new IllegalStateException("Too many pending waits (limit " + maxPending + ")");
        }
        pending.put(ticket.token(), new Registered(runId, ticket));
        try {
            persist();
        } catch (RuntimeException e) {
            pending.remove(ticket.token());
            throw e;
        }
        return ticket;
    }

    @Override
    public synchronized Optional<Registered> take(String token) {
        Registered removed = pending.remove(token);
        if (removed == null) {
            return Optional.empty();
        }
        try {
            persist();
        } catch (RuntimeException e) {
            pending.put(token, removed);
            throw e;
        }
        return Optional.of(removed);
    }

    @Override
    public synchronized Optional<Registered> find(String token) {
        return Optional.ofNullable(pending.get(token));
    }

    @Override
    public synchronized Optional<Registered> findByNode(String runId, String nodeId) {
        return pending.values().stream()
                .filter(r -> r.runId().equals(runId) && r.ticket().nodeId().equals(nodeId)).findFirst();
    }

    @Override
    public synchronized List<Registered> due(Instant now) {
        List<Registered> out = new ArrayList<>();
        for (Registered r : pending.values()) {
            Instant d = r.ticket().dueAt();
            if ("timer".equals(r.ticket().kind()) && d != null && !d.isAfter(now)) {
                out.add(r);
            }
        }
        out.sort(Comparator.comparing(r -> r.ticket().dueAt()));
        return out;
    }

    @Override
    public synchronized List<Registered> listByRun(String runId) {
        return pending.values().stream().filter(r -> r.runId().equals(runId)).toList();
    }

    @Override
    public synchronized List<Registered> listByKind(String kind, int limit) {
        List<Registered> out = new ArrayList<>();
        for (Registered r : pending.values()) {
            if (r.ticket().kind().equals(kind)) {
                out.add(r);
            }
        }
        out.sort(Comparator.comparing(r -> r.ticket().token()));
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }

    @Override
    public synchronized Optional<Registered> findMessage(String name, String correlationKey) {
        return pending.values().stream().filter(r -> "message".equals(r.ticket().kind())
                && name.equals(r.ticket().messageName()) && Objects.equals(correlationKey, r.ticket().correlationKey()))
                .findFirst();
    }

    @Override
    public synchronized void bufferMessage(String name, String correlationKey, Map<String, Object> payload) {
        String k = name + "\u001f" + correlationKey;
        List<Map<String, Object>> l = buffered.get(k);
        if (l == null && buffered.size() >= MAX_BUFFERED_KEYS) {
            throw new IllegalStateException("Too many undelivered message keys");
        }
        if (l != null && l.size() >= MAX_BUFFERED_PER_KEY) {
            throw new IllegalStateException("Too many undelivered messages for " + name + "/" + correlationKey);
        }
        boolean created = l == null;
        if (created) {
            l = new ArrayList<>();
            buffered.put(k, l);
        }
        Map<String, Object> copy = Map.copyOf(payload);
        l.add(copy);
        try {
            persist();
        } catch (RuntimeException e) {
            l.remove(l.size() - 1);
            if (created) {
                buffered.remove(k);
            }
            throw e;
        }
    }

    @Override
    public synchronized Optional<Map<String, Object>> takeBuffered(String name, String correlationKey) {
        String k = name + "\u001f" + correlationKey;
        List<Map<String, Object>> l = buffered.get(k);
        if (l == null || l.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> m = l.remove(0);
        boolean emptied = l.isEmpty();
        if (emptied) {
            buffered.remove(k);
        }
        try {
            persist();
        } catch (RuntimeException e) {
            if (emptied) {
                buffered.put(k, l);
            }
            l.add(0, m);
            throw e;
        }
        return Optional.of(m);
    }

    public synchronized int size() {
        return pending.size();
    }

    // ---- persistence

    private void persist() {
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("version", VERSION);
        List<Object> waits = new ArrayList<>();
        for (Registered r : pending.values()) {
            WaitTicket t = r.ticket();
            Map<String, Object> w = new LinkedHashMap<>();
            w.put("runId", r.runId());
            w.put("token", t.token());
            w.put("nodeId", t.nodeId());
            w.put("kind", t.kind());
            w.put("info", t.info());
            w.put("dueAtMs", t.dueAt() == null ? null : t.dueAt().toEpochMilli());
            w.put("messageName", t.messageName());
            w.put("correlationKey", t.correlationKey());
            waits.add(w);
        }
        doc.put("pending", waits);
        List<Object> msgs = new ArrayList<>();
        for (Map.Entry<String, List<Map<String, Object>>> e : buffered.entrySet()) {
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("key", e.getKey());
            b.put("messages", new ArrayList<Object>(e.getValue()));
            msgs.add(b);
        }
        doc.put("buffered", msgs);

        Path tmp = file.resolveSibling(FILE + ".tmp");
        try {
            byte[] bytes = Json.write(doc).getBytes(StandardCharsets.UTF_8);
            try {
                Files.deleteIfExists(tmp);
                try {
                    Files.createFile(tmp, java.nio.file.attribute.PosixFilePermissions
                            .asFileAttribute(PosixFilePermissions.fromString("rw-------")));
                } catch (UnsupportedOperationException notPosix) {
                    Files.createFile(tmp);
                }
                try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                    ch.write(java.nio.ByteBuffer.wrap(bytes));
                    ch.force(true);
                }
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            // the message names the file, never its content
            throw new IllegalStateException("Cannot save the wait registry " + file, e);
        }
    }

    @SuppressWarnings("unchecked")
    private void load() {
        if (!Files.exists(file)) {
            return;
        }
        String problem = "Cannot read the wait registry " + file + ": move it away to start with no pending waits, or restore it";
        try {
            Object parsed = Json.read(Files.readString(file, StandardCharsets.UTF_8));
            if (!(parsed instanceof Map<?, ?> doc)) {
                throw new IllegalStateException(problem);
            }
            Object v = doc.get("version");
            if (!(v instanceof Number n) || n.intValue() != VERSION) {
                throw new IllegalStateException("The wait registry " + file + " has a version this release does not know"
                        + " (expected " + VERSION + "); it was written by a different release");
            }
            for (Object o : (List<Object>) doc.get("pending")) {
                Map<String, Object> w = (Map<String, Object>) o;
                Object due = w.get("dueAtMs");
                Map<String, Object> info = (Map<String, Object>) w.get("info");
                WaitTicket t = new WaitTicket((String) w.get("token"), (String) w.get("nodeId"), (String) w.get("kind"),
                        info == null ? Map.of() : info,
                        due instanceof Number d ? Instant.ofEpochMilli(d.longValue()) : null,
                        (String) w.get("messageName"), (String) w.get("correlationKey"));
                pending.put(t.token(), new Registered((String) w.get("runId"), t));
            }
            for (Object o : (List<Object>) doc.get("buffered")) {
                Map<String, Object> b = (Map<String, Object>) o;
                List<Map<String, Object>> l = new ArrayList<>();
                for (Object m : (List<Object>) b.get("messages")) {
                    l.add(Map.copyOf((Map<String, Object>) m));
                }
                buffered.put((String) b.get("key"), l);
            }
        } catch (IllegalStateException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            // no cause and no parser message: either could quote the file's content
            pending.clear();
            buffered.clear();
            throw new IllegalStateException(problem);
        }
    }
}
