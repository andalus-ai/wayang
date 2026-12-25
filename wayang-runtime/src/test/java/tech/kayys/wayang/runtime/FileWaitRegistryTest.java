package tech.kayys.wayang.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.testkit.WaitRegistryContract;

class FileWaitRegistryTest {

    private static Path dir() throws IOException {
        return Files.createTempDirectory("wayang-waits");
    }

    @Test
    void satisfiesTheRegistryContract() {
        WaitRegistryContract.verify(() -> {
            try {
                return new FileWaitRegistry(dir());
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    @Test
    void aRestartedRegistryFindsTheSameTicketsAndAReDispatchedNodeReAttachesToItsTicket() throws Exception {
        Path d = dir();
        Instant due = Instant.parse("2030-01-01T00:00:00Z");
        FileWaitRegistry before = new FileWaitRegistry(d);
        before.register("run-1", new WaitTicket("tok-human", "approve", "human",
                Map.of("title", "Approve", "amount", 42, "nested", Map.of("a", List.of("x", "y")))));
        before.register("run-1", new WaitTicket("tok-timer", "pause", "timer", Map.of(), due, null, null));
        before.register("run-2", new WaitTicket("tok-msg", "await", "message", Map.of(), null, "paid", "A-1"));
        before.bufferMessage("shipped", "B-2", Map.of("carrier", "dhl"));

        FileWaitRegistry after = new FileWaitRegistry(d); // the process restarted

        assertEquals(3, after.size());
        WaitTicket human = after.find("tok-human").orElseThrow().ticket();
        assertEquals("approve", human.nodeId());
        assertEquals("Approve", human.info().get("title"));
        assertEquals(0, new java.math.BigDecimal("42").compareTo((java.math.BigDecimal) human.info().get("amount")));
        assertEquals(due, after.find("tok-timer").orElseThrow().ticket().dueAt());
        assertEquals("tok-msg", after.findMessage("paid", "A-1").orElseThrow().ticket().token());
        assertEquals(List.of("tok-timer"), after.due(due).stream().map(r -> r.ticket().token()).toList());
        assertEquals(Map.of("carrier", "dhl"), after.takeBuffered("shipped", "B-2").orElseThrow());

        // the engine hands the interrupted node out again; it registers a new ticket and gets the old one back
        WaitTicket again = after.register("run-1", new WaitTicket("tok-new", "approve", "human", Map.of("title", "Approve")));
        assertEquals("tok-human", again.token());
        assertEquals(3, after.size());
    }

    @Test
    void whatWasTakenOrConsumedStaysGoneAfterARestart() throws Exception {
        Path d = dir();
        FileWaitRegistry before = new FileWaitRegistry(d);
        before.register("run-1", new WaitTicket("t1", "a", "human", Map.of()));
        before.register("run-1", new WaitTicket("t2", "b", "human", Map.of()));
        before.bufferMessage("m", "k", Map.of("n", 1));
        before.bufferMessage("m", "k", Map.of("n", 2));
        assertTrue(before.take("t1").isPresent());
        assertEquals(1, ((Number) before.takeBuffered("m", "k").orElseThrow().get("n")).intValue());

        FileWaitRegistry after = new FileWaitRegistry(d);

        assertFalse(after.find("t1").isPresent());
        assertTrue(after.find("t2").isPresent());
        assertEquals(2, ((Number) after.takeBuffered("m", "k").orElseThrow().get("n")).intValue());
        assertFalse(after.takeBuffered("m", "k").isPresent());
    }

    @Test
    void anUnreadableFileStopsTheStartWithoutQuotingItsContent() throws Exception {
        Path d = dir();
        Files.writeString(d.resolve("waits.json"), "{\"version\":1,\"pending\":[{\"token\":\"secret-token-123\", oops");

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> new FileWaitRegistry(d));

        assertTrue(e.getMessage().contains("waits.json"));
        assertFalse(e.getMessage().contains("secret-token-123"));
        assertEquals(null, e.getCause(), "a parser message could quote the file");
    }

    @Test
    void aFileFromAnotherVersionStopsTheStart() throws Exception {
        Path d = dir();
        Files.writeString(d.resolve("waits.json"), "{\"version\":99,\"pending\":[],\"buffered\":[]}");

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> new FileWaitRegistry(d));

        assertTrue(e.getMessage().contains("version"));
    }

    @Test
    void theNumberOfPendingWaitsIsBoundedAndARefusedRegisterChangesNothing() throws Exception {
        Path d = dir();
        FileWaitRegistry r = new FileWaitRegistry(d, 2);
        r.register("run", new WaitTicket("t1", "a", "human", Map.of()));
        r.register("run", new WaitTicket("t2", "b", "human", Map.of()));

        assertThrows(IllegalStateException.class, () -> r.register("run", new WaitTicket("t3", "c", "human", Map.of())));

        assertEquals(2, r.size());
        assertEquals(2, new FileWaitRegistry(d, 2).size());
        // an existing node still re-attaches when the registry is full
        assertEquals("t1", r.register("run", new WaitTicket("t9", "a", "human", Map.of())).token());
    }

    @Test
    void aFailedSaveLeavesTheRegistryAsItWasAndNoTemporaryFileBehind() throws Exception {
        Path d = dir();
        FileWaitRegistry r = new FileWaitRegistry(d);
        r.register("run", new WaitTicket("t1", "a", "human", Map.of()));
        assertFalse(Files.exists(d.resolve("waits.json.tmp")), "a successful save leaves no temporary file");

        // make the target a directory so the atomic move cannot replace it
        Files.delete(d.resolve("waits.json"));
        Files.createDirectory(d.resolve("waits.json"));
        Files.createFile(d.resolve("waits.json").resolve("keep"));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> r.register("run", new WaitTicket("t2", "b", "human", Map.of())));

        assertTrue(e.getMessage().contains("waits.json"));
        assertEquals(1, r.size(), "the refused ticket is not kept in memory either");
        assertFalse(r.find("t2").isPresent());
        assertFalse(Files.exists(d.resolve("waits.json.tmp")));
    }

    @Test
    void concurrentRegistrationsAreAllSaved() throws Exception {
        Path d = dir();
        FileWaitRegistry r = new FileWaitRegistry(d);
        int n = 32;
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> done = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int k = i;
            done.add(pool.submit(() -> {
                go.await();
                r.register("run-" + (k % 4), new WaitTicket("t" + k, "node-" + k, "human", Map.of()));
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : done) {
            f.get();
        }
        pool.shutdown();

        assertEquals(n, r.size());
        assertEquals(n, new FileWaitRegistry(d).size());
    }

    @Test
    void forDirFallsBackToMemoryWithoutADirectory() {
        assertInstanceOf(WaitRegistry.InMemory.class, FileWaitRegistry.forDir(null));
        assertInstanceOf(WaitRegistry.InMemory.class, FileWaitRegistry.forDir("  "));
    }
}
