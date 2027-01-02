package tech.kayys.wayang.integration.spi.extension;

import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Strict semantic version used for deterministic extension compatibility checks. */
public record ExtensionVersion(int major, int minor, int patch, String qualifier)
        implements Comparable<ExtensionVersion> {
    private static final Pattern FORMAT = Pattern.compile("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(?:-([0-9A-Za-z.-]+))?");

    public ExtensionVersion {
        if (major < 0 || minor < 0 || patch < 0) throw new IllegalArgumentException("Version numbers must be non-negative");
        if (qualifier != null && qualifier.isBlank()) throw new IllegalArgumentException("qualifier must not be blank");
    }

    public static ExtensionVersion parse(String value) {
        Objects.requireNonNull(value, "version");
        Matcher matcher = FORMAT.matcher(value);
        if (!matcher.matches()) throw new IllegalArgumentException("Invalid semantic version: " + value);
        try {
            return new ExtensionVersion(Integer.parseInt(matcher.group(1)),
                    Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3)), matcher.group(4));
        } catch (NumberFormatException overflow) {
            throw new IllegalArgumentException("Version component is too large: " + value, overflow);
        }
    }

    @Override
    public int compareTo(ExtensionVersion other) {
        int result = Integer.compare(major, other.major);
        if (result == 0) result = Integer.compare(minor, other.minor);
        if (result == 0) result = Integer.compare(patch, other.patch);
        if (result != 0) return result;
        if (qualifier == null) return other.qualifier == null ? 0 : 1;
        if (other.qualifier == null) return -1;
        return qualifier.compareTo(other.qualifier);
    }

    @Override public String toString() {
        return major + "." + minor + "." + patch + (qualifier == null ? "" : "-" + qualifier);
    }
}
