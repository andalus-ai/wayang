package tech.kayys.wayang.integration.ir;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SplitOptionsTest {
    @Test void acceptsBoundedBodyAndTokenizationContracts() {
        assertEquals(100, new SplitOptions(SplitOptions.ExpressionKind.BODY, null, null,
                false, false, 100).maxParts());
        assertEquals(",", new SplitOptions(SplitOptions.ExpressionKind.TOKENIZE, null, ",",
                true, false, 100).delimiter());
    }

    @Test void rejectsExpressionFieldsThatDoNotBelongToTheSelectedKind() {
        assertThrows(IllegalArgumentException.class, () -> new SplitOptions(
                SplitOptions.ExpressionKind.BODY, "items", null, false, false, 10));
        assertThrows(IllegalArgumentException.class, () -> new SplitOptions(
                SplitOptions.ExpressionKind.HEADER, "items", ",", false, false, 10));
        assertThrows(IllegalArgumentException.class, () -> new SplitOptions(
                SplitOptions.ExpressionKind.TOKENIZE, "items", ",", false, false, 10));
    }

    @Test void rejectsUnboundedOrMalformedSplitContracts() {
        assertThrows(IllegalArgumentException.class, () -> new SplitOptions(
                SplitOptions.ExpressionKind.BODY, "${body}", null, false, false, 10));
        assertThrows(IllegalArgumentException.class, () -> new SplitOptions(
                SplitOptions.ExpressionKind.TOKENIZE, null, "", false, false, 10));
        assertThrows(IllegalArgumentException.class, () -> new SplitOptions(
                SplitOptions.ExpressionKind.BODY, null, null, false, false, 0));
        assertThrows(IllegalArgumentException.class, () -> new SplitOptions(
                SplitOptions.ExpressionKind.HEADER, " ", null, false, false, 10));
    }
}
