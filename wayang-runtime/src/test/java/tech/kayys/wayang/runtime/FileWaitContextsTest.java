package tech.kayys.wayang.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class FileWaitContextsTest {

    private static Path dir() throws IOException {
        return Files.createTempDirectory("wayang-contexts");
    }

    @Test
    void aRestartedStoreReturnsTheContextWithPlainNumberTypes() throws Exception {
        Path d = dir();
        new FileWaitContexts(d).put("tok", new WaitContexts.Context("review", 2,
                Map.of("id", "review", "retries", 3, "nested", Map.of("list", List.of(1, 2.5, "x"))),
                Map.of("amount", 42, "big", 10_000_000_000L, "ratio", 0.25, "who", "Ana")));

        WaitContexts.Context c = new FileWaitContexts(d).find("tok").orElseThrow();

        assertEquals("review", c.nodeId());
        assertEquals(2, c.attempt());
        assertEquals(Integer.valueOf(3), c.nodeConfiguration().get("retries"));
        assertEquals(Integer.valueOf(42), c.vars().get("amount"));
        assertEquals(Long.valueOf(10_000_000_000L), c.vars().get("big"));
        assertEquals(Double.valueOf(0.25), c.vars().get("ratio"));
        assertEquals(List.of(1, 2.5, "x"), ((Map<?, ?>) c.nodeConfiguration().get("nested")).get("list"));
    }

    @Test
    void aRemovedContextStaysGoneAfterARestart() throws Exception {
        Path d = dir();
        FileWaitContexts a = new FileWaitContexts(d);
        a.put("t1", new WaitContexts.Context("a", 1, Map.of(), Map.of()));
        a.put("t2", new WaitContexts.Context("b", 1, Map.of(), Map.of()));
        a.remove("t1");
        a.remove("missing");

        FileWaitContexts b = new FileWaitContexts(d);

        assertFalse(b.find("t1").isPresent());
        assertTrue(b.find("t2").isPresent());
        assertEquals(1, b.size());
    }

    @Test
    void aContextThatIsTooLargeIsRefusedAndNothingIsKept() throws Exception {
        Path d = dir();
        FileWaitContexts a = new FileWaitContexts(d);
        String huge = "x".repeat(FileWaitContexts.MAX_CONTEXT_CHARS);

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> a.put("big", new WaitContexts.Context("n", 1, Map.of(), Map.of("blob", huge))));

        assertFalse(e.getMessage().contains("xxxx"));
        assertEquals(0, a.size());
        assertEquals(0, new FileWaitContexts(d).size());
    }

    @Test
    void theNumberOfWaitingNodesIsBoundedButAnExistingOneCanBeReplaced() throws Exception {
        FileWaitContexts a = new FileWaitContexts(dir(), 2);
        a.put("t1", new WaitContexts.Context("a", 1, Map.of(), Map.of()));
        a.put("t2", new WaitContexts.Context("b", 1, Map.of(), Map.of()));

        assertThrows(IllegalStateException.class, () -> a.put("t3", new WaitContexts.Context("c", 1, Map.of(), Map.of())));
        a.put("t1", new WaitContexts.Context("a", 2, Map.of(), Map.of())); // a re-dispatched node parks again

        assertEquals(2, a.size());
        assertEquals(2, a.find("t1").orElseThrow().attempt());
    }

    @Test
    void anUnreadableFileStopsTheStartWithoutQuotingItsContent() throws Exception {
        Path d = dir();
        Files.writeString(d.resolve("wait-contexts.json"), "{\"version\":1,\"contexts\":[{\"vars\":{\"pin\":\"secret-1234\" oops");

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> new FileWaitContexts(d));

        assertTrue(e.getMessage().contains("wait-contexts.json"));
        assertFalse(e.getMessage().contains("secret-1234"));
        assertEquals(null, e.getCause());
    }

    @Test
    void aFileFromAnotherVersionStopsTheStart() throws Exception {
        Path d = dir();
        Files.writeString(d.resolve("wait-contexts.json"), "{\"version\":99,\"contexts\":[]}");

        assertTrue(assertThrows(IllegalStateException.class, () -> new FileWaitContexts(d)).getMessage().contains("version"));
    }

    @Test
    void aFailedSaveLeavesTheStoreAsItWas() throws Exception {
        Path d = dir();
        FileWaitContexts a = new FileWaitContexts(d);
        a.put("t1", new WaitContexts.Context("a", 1, Map.of(), Map.of()));
        Files.delete(d.resolve("wait-contexts.json"));
        Files.createDirectory(d.resolve("wait-contexts.json"));
        Files.createFile(d.resolve("wait-contexts.json").resolve("keep"));

        assertThrows(IllegalStateException.class, () -> a.put("t2", new WaitContexts.Context("b", 1, Map.of(), Map.of())));
        assertThrows(IllegalStateException.class, () -> a.remove("t1"));

        assertEquals(1, a.size());
        assertTrue(a.find("t1").isPresent());
        assertFalse(a.find("t2").isPresent());
    }

    @Test
    void aTimeLimitSurvivesARestartAndOnlyDueWaitsAreListedAsExpired() throws Exception {
        Path d = dir();
        FileWaitContexts a = new FileWaitContexts(d);
        a.put("due", new WaitContexts.Context("a", 1, Map.of(), Map.of(), 1_000L));
        a.put("later", new WaitContexts.Context("b", 1, Map.of(), Map.of(), 5_000L));
        a.put("unlimited", new WaitContexts.Context("c", 1, Map.of(), Map.of()));

        FileWaitContexts b = new FileWaitContexts(d);

        assertEquals(Long.valueOf(1_000L), b.find("due").orElseThrow().expiresAtMillis());
        assertEquals(null, b.find("unlimited").orElseThrow().expiresAtMillis());
        assertEquals(List.of(), b.expiredTokens(999L), "nothing is due before its limit");
        assertEquals(List.of("due"), b.expiredTokens(1_000L), "a limit equal to now is due");
        assertEquals(List.of("due", "later"), b.expiredTokens(5_000L));
        WaitContexts.InMemory mem = new WaitContexts.InMemory();
        mem.put("due", new WaitContexts.Context("a", 1, Map.of(), Map.of(), 1_000L));
        mem.put("unlimited", new WaitContexts.Context("c", 1, Map.of(), Map.of()));
        assertEquals(List.of("due"), mem.expiredTokens(9_999L), "the in-memory store follows the same rule");
    }

    @Test
    void aFileWrittenBeforeTimeLimitsExistedStillLoadsWithNoLimit() throws Exception {
        Path d = dir();
        Files.writeString(d.resolve("wait-contexts.json"),
                "{\"version\":1,\"contexts\":[{\"token\":\"old\",\"nodeId\":\"review\",\"attempt\":1,\"nodeConfiguration\":{},\"vars\":{}}]}");

        WaitContexts.Context c = new FileWaitContexts(d).find("old").orElseThrow();

        assertEquals("review", c.nodeId());
        assertEquals(null, c.expiresAtMillis());
    }

    @Test
    void forDirFallsBackToMemoryWithoutADirectory() {
        assertInstanceOf(WaitContexts.InMemory.class, FileWaitContexts.forDir(null));
        assertInstanceOf(WaitContexts.InMemory.class, FileWaitContexts.forDir(" "));
    }
    @Test
    void aStoreThatKeepsNoLimitsNeverReportsAnExpiredWait() {
        // like the JDBC store: it implements only put, find and remove, so it must still compile and report nothing as expired
        WaitContexts bare = new WaitContexts() {
            @Override
            public void put(String token, Context context) { }

            @Override
            public java.util.Optional<Context> find(String token) {
                return java.util.Optional.empty();
            }

            @Override
            public void remove(String token) { }
        };
        assertEquals(List.of(), bare.expiredTokens(Long.MAX_VALUE));
    }
}
