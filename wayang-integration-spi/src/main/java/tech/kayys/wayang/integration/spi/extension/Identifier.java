package tech.kayys.wayang.integration.spi.extension;

import java.util.regex.Pattern;

final class Identifier {
    private static final Pattern FORMAT = Pattern.compile("[a-z][a-z0-9]*(?:[._-][a-z0-9]+)*");
    private Identifier() { }
    static String require(String value, String field) {
        if (value == null || value.length() > 128 || !FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException(field + " must be a lowercase logical identifier (max 128 characters)");
        }
        return value;
    }
}
