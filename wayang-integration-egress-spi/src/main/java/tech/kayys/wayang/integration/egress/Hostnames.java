package tech.kayys.wayang.integration.egress;

import java.net.IDN;
import java.util.Locale;
import java.util.regex.Pattern;

final class Hostnames {
    private static final Pattern IPV4 = Pattern.compile("[0-9.]+");

    private Hostnames() {}

    static String normalize(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("hostname must not be blank");
        String host = value.trim();
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        if (host.isBlank() || host.contains("*") || host.contains("/") || host.contains(":")
                || host.contains("@") || host.contains("%") || IPV4.matcher(host).matches()) {
            throw new IllegalArgumentException("host must be an exact DNS hostname, not an IP, wildcard, or URL");
        }
        final String ascii;
        try {
            ascii = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("invalid DNS hostname", exception);
        }
        if (ascii.length() > 253 || ascii.isBlank()
                || java.util.Arrays.stream(ascii.split("\\.", -1)).anyMatch(label ->
                    label.isEmpty() || label.length() > 63 || label.startsWith("-") || label.endsWith("-"))) {
            throw new IllegalArgumentException("invalid DNS hostname");
        }
        return ascii;
    }
}