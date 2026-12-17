package tech.kayys.wayang.generator.planner;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Small dependency-free SemVer parser/comparator used only to verify resolved template-pack pins. */
final class SemanticVersion implements Comparable<SemanticVersion> {
    private final int major;
    private final int minor;
    private final int patch;
    private final List<String> prerelease;

    private SemanticVersion(int major, int minor, int patch, List<String> prerelease) {
        this.major = major;
        this.minor = minor;
        this.patch = patch;
        this.prerelease = prerelease;
    }

    static SemanticVersion parse(String value) {
        Objects.requireNonNull(value, "version");
        if (!value.matches("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(-[0-9A-Za-z.-]+)?(\\+[0-9A-Za-z.-]+)?")) {
            throw new IllegalArgumentException("Invalid semantic version: " + value);
        }
        String[] buildParts = value.split("\\+", -1);
        if (buildParts.length == 2) {
            for (String identifier : buildParts[1].split("\\.", -1)) {
                if (identifier.isBlank()) {
                    throw new IllegalArgumentException("Invalid semantic-version build metadata: " + value);
                }
            }
        }
        String withoutBuild = buildParts[0];
        String[] coreAndPre = withoutBuild.split("-", 2);
        String[] core = coreAndPre[0].split("\\.");
        List<String> pre = new ArrayList<>();
        if (coreAndPre.length == 2) {
            for (String part : coreAndPre[1].split("\\.", -1)) {
                if (part.isBlank() || (part.matches("[0-9]+") && part.length() > 1 && part.startsWith("0"))) {
                    throw new IllegalArgumentException("Invalid semantic-version prerelease: " + value);
                }
                pre.add(part);
            }
        }
        try {
            return new SemanticVersion(Integer.parseInt(core[0]), Integer.parseInt(core[1]),
                    Integer.parseInt(core[2]), List.copyOf(pre));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Semantic-version component is too large: " + value, ex);
        }
    }

    @Override
    public int compareTo(SemanticVersion other) {
        int result = Integer.compare(major, other.major);
        if (result == 0) result = Integer.compare(minor, other.minor);
        if (result == 0) result = Integer.compare(patch, other.patch);
        if (result != 0) return result;
        if (prerelease.isEmpty()) return other.prerelease.isEmpty() ? 0 : 1;
        if (other.prerelease.isEmpty()) return -1;
        int length = Math.min(prerelease.size(), other.prerelease.size());
        for (int i = 0; i < length; i++) {
            String left = prerelease.get(i), right = other.prerelease.get(i);
            boolean leftNumeric = left.matches("[0-9]+"), rightNumeric = right.matches("[0-9]+");
            if (leftNumeric && rightNumeric) result = compareNumericIdentifiers(left, right);
            else if (leftNumeric != rightNumeric) result = leftNumeric ? -1 : 1;
            else result = left.compareTo(right);
            if (result != 0) return result;
        }
        return Integer.compare(prerelease.size(), other.prerelease.size());
    }

    private int compareNumericIdentifiers(String left, String right) {
        if (left.length() != right.length()) return Integer.compare(left.length(), right.length());
        return left.compareTo(right);
    }

    int major() { return major; }
    int minor() { return minor; }
    int patch() { return patch; }
    boolean hasPrerelease() { return !prerelease.isEmpty(); }

    boolean sameCore(SemanticVersion other) {
        return major == other.major && minor == other.minor && patch == other.patch;
    }

}
