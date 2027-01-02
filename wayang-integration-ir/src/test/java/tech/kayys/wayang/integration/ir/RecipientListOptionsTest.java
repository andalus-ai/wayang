package tech.kayys.wayang.integration.ir;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class RecipientListOptionsTest {
    @Test void acceptsStaticAndAllowlistedDynamicDestinations() {
        var options = new RecipientListOptions(List.of("east"), "destinations",
                Set.of("east", "west"), true, false, 10, 4);
        assertTrue(options.allowedEndpointIds().contains("west"));
    }
    @Test void rejectsUnallowlistedStaticTargetsAndUnboundedLists() {
        assertThrows(IllegalArgumentException.class, () -> new RecipientListOptions(
                List.of("outside"), null, Set.of("east"), false, false, 10, 1));
        assertThrows(IllegalArgumentException.class, () -> new RecipientListOptions(
                List.of(), "targets", Set.of(), true, false, 65, 4));
        assertThrows(IllegalArgumentException.class, () -> new RecipientListOptions(
                List.of(), null, Set.of(), false, false, 10, 1));
    }
}
