package tech.kayys.wayang.api.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class WsSessionErrorSanitizationTest {

    @Test
    void malformedFramesDoNotExposeParserExceptionDetails() {
        List<String> frames = new ArrayList<>();
        WsSession session = new WsSession(null, null, frames::add, Clock.systemUTC());

        session.onText("{");

        assertEquals(1, frames.size());
        assertTrue(frames.getFirst().contains("\"ok\":false"));
        assertTrue(frames.getFirst().contains("Request could not be processed"));
        assertFalse(frames.getFirst().contains("Bad frame:"));
    }
}
