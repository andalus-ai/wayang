package tech.kayys.wayang.generator.planner;

import java.util.Objects;

/** A manifest-declared template-pack requirement. The range is resolved before planning. */
public record TemplatePackRequirement(String id, String versionRange, boolean optional) {
    public TemplatePackRequirement(String id, String versionRange) {
        this(id, versionRange, false);
    }

    public TemplatePackRequirement {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(versionRange, "versionRange");
        if (!id.matches("[a-z][a-z0-9]*(\\.[a-z][a-z0-9-]*)+")) {
            throw new IllegalArgumentException("Template-pack ID must be a reverse-domain identifier");
        }
        if (versionRange.isBlank() || versionRange.length() > 128
                || !versionRange.matches("[0-9A-Za-z*^~<>=|. -]+")) {
            throw new IllegalArgumentException("Invalid template-pack version range");
        }
    }
}
