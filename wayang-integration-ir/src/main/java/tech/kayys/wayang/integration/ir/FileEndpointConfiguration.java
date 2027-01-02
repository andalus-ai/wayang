package tech.kayys.wayang.integration.ir;

import java.util.Arrays;
import java.util.Objects;
import java.util.regex.Pattern;

/** File endpoint contract resolved against a trusted runtime-owned storage policy. */
public record FileEndpointConfiguration(String storagePolicyId, String relativeDirectory,
        Operation operation, String fileNamePattern, long maxFileBytes, int maxMessagesPerPoll,
        boolean moveAfterRead) {
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");
    public enum Operation { READ, WRITE }
    public FileEndpointConfiguration {
        Objects.requireNonNull(storagePolicyId, "storagePolicyId");
        Objects.requireNonNull(relativeDirectory, "relativeDirectory");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(fileNamePattern, "fileNamePattern");
        if (!ID.matcher(storagePolicyId).matches()) throw new IllegalArgumentException("Invalid storage policy ID");
        if (relativeDirectory.startsWith("/") || relativeDirectory.contains("\\")
                || relativeDirectory.matches("^[A-Za-z]:.*")
                || Arrays.asList(relativeDirectory.split("/")).contains(".."))
            throw new IllegalArgumentException("File directory must be relative and cannot traverse parents");
        if (relativeDirectory.equals(".")) relativeDirectory = "";
        if (!relativeDirectory.isEmpty()) {
            for (String segment : relativeDirectory.split("/", -1)) {
                if (segment.isBlank() || ".".equals(segment)) {
                    throw new IllegalArgumentException("relativeDirectory must not contain empty or dot path segments");
                }
            }
        }
        if (fileNamePattern.isBlank() || fileNamePattern.length() > 256
                || fileNamePattern.contains("/") || fileNamePattern.contains("\\")
                || fileNamePattern.contains("..")) throw new IllegalArgumentException("Invalid filename pattern");
        if (maxFileBytes < 1 || maxFileBytes > 1_073_741_824L) throw new IllegalArgumentException("Invalid maxFileBytes");
        if (maxMessagesPerPoll < 1 || maxMessagesPerPoll > 10_000) throw new IllegalArgumentException("Invalid maxMessagesPerPoll");
        if (operation == Operation.WRITE && moveAfterRead) throw new IllegalArgumentException("moveAfterRead requires READ");
    }
}
