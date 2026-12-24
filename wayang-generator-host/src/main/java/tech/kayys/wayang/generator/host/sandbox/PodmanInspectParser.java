package tech.kayys.wayang.generator.host.sandbox;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Strictly parses the bounded JSON document returned by Podman inspect.
 *
 * <p>This is a data parser, not a security attestor. HostConfig values describe
 * configured container settings and must not be treated as effective kernel
 * enforcement. RuntimeObservation still requires independent runtime inspectors.</p>
 */
public final class PodmanInspectParser {
    private static final int MAX_DOCUMENT_BYTES = 4 * 1024 * 1024;
    private static final JsonFactory JSON_FACTORY = JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(32)
                    .maxStringLength(65_536)
                    .maxNumberLength(64)
                    .build())
            .build();
    private static final ObjectMapper MAPPER = new ObjectMapper(JSON_FACTORY);

    public record ContainerState(
            Boolean running,
            String status,
            Long pid,
            Long exitCode,
            String cgroupPath) {}

    public record HostConfiguration(
            String networkMode,
            Boolean readOnlyRootFilesystem,
            Boolean privileged,
            String pidMode,
            String ipcMode,
            String utsMode,
            String userNamespaceMode,
            List<String> capabilityDrops,
            List<String> securityOptions,
            Long memoryBytes,
            Long processLimit) {
        public HostConfiguration {
            capabilityDrops = capabilityDrops == null ? List.of() : List.copyOf(capabilityDrops);
            securityOptions = securityOptions == null ? List.of() : List.copyOf(securityOptions);
        }
    }

    public record Mount(
            String type,
            String source,
            String destination,
            String mode,
            Boolean readWrite,
            String propagation) {}

    public record ContainerDocument(
            String id,
            String imageId,
            String imageName,
            ContainerState state,
            HostConfiguration hostConfiguration,
            List<Mount> mounts) {
        public ContainerDocument {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(hostConfiguration, "hostConfiguration");
            mounts = List.copyOf(mounts);
        }
    }

    public ContainerDocument parse(byte[] document) {
        Objects.requireNonNull(document, "document");
        if (document.length == 0 || document.length > MAX_DOCUMENT_BYTES) {
            throw new IllegalArgumentException("Podman inspect document is empty or exceeds the byte limit");
        }
        try (var parser = JSON_FACTORY.createParser(document)) {
            JsonNode root = MAPPER.readTree(parser);
            if (root == null || !root.isArray() || root.size() != 1) {
                throw invalid("Expected exactly one container object in the inspect array");
            }
            if (parser.nextToken() != null) {
                throw invalid("Trailing JSON content is not permitted");
            }
            return parseContainer(root.get(0));
        } catch (IOException | RuntimeException failure) {
            if (failure instanceof IllegalArgumentException illegal) {
                throw illegal;
            }
            throw new IllegalArgumentException("Podman inspect JSON is malformed or violates the supported schema", failure);
        }
    }

    private static ContainerDocument parseContainer(JsonNode root) {
        requireObject(root, "container");
        String id = requiredText(root, "Id", "container");
        if (!id.matches("[a-fA-F0-9]{12,64}")) {
            throw invalid("Container Id must be a full hexadecimal identifier");
        }
        String imageId = optionalText(root, "Image", "container");
        String imageName = optionalText(root, "ImageName", "container");

        JsonNode stateNode = requiredObject(root, "State", "container");
        ContainerState state = new ContainerState(
                optionalBoolean(stateNode, "Running", "State"),
                optionalText(stateNode, "Status", "State"),
                optionalLong(stateNode, "Pid", "State"),
                optionalLong(stateNode, "ExitCode", "State"),
                optionalText(stateNode, "CgroupPath", "State"));

        JsonNode hostNode = requiredObject(root, "HostConfig", "container");
        HostConfiguration host = new HostConfiguration(
                optionalText(hostNode, "NetworkMode", "HostConfig"),
                optionalBoolean(hostNode, "ReadonlyRootfs", "HostConfig"),
                optionalBoolean(hostNode, "Privileged", "HostConfig"),
                optionalText(hostNode, "PidMode", "HostConfig"),
                optionalText(hostNode, "IpcMode", "HostConfig"),
                optionalText(hostNode, "UTSMode", "HostConfig"),
                optionalText(hostNode, "UsernsMode", "HostConfig"),
                optionalTextList(hostNode, "CapDrop", "HostConfig"),
                optionalTextList(hostNode, "SecurityOpt", "HostConfig"),
                optionalLong(hostNode, "Memory", "HostConfig"),
                optionalLong(hostNode, "PidsLimit", "HostConfig"));

        JsonNode mountsNode = requiredArray(root, "Mounts", "container");
        List<Mount> mounts = new ArrayList<>(mountsNode.size());
        for (int i = 0; i < mountsNode.size(); i++) {
            JsonNode mount = mountsNode.get(i);
            requireObject(mount, "Mounts[" + i + "]");
            mounts.add(new Mount(
                    optionalText(mount, "Type", "Mounts[" + i + "]"),
                    optionalText(mount, "Source", "Mounts[" + i + "]"),
                    optionalText(mount, "Destination", "Mounts[" + i + "]"),
                    optionalText(mount, "Mode", "Mounts[" + i + "]"),
                    optionalBoolean(mount, "RW", "Mounts[" + i + "]"),
                    optionalText(mount, "Propagation", "Mounts[" + i + "]")));
        }
        return new ContainerDocument(id, imageId, imageName, state, host, mounts);
    }

    private static JsonNode requiredObject(JsonNode parent, String field, String context) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isObject()) {
            throw invalid(context + "." + field + " must be an object");
        }
        return value;
    }

    private static JsonNode requiredArray(JsonNode parent, String field, String context) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isArray()) {
            throw invalid(context + "." + field + " must be an array");
        }
        return value;
    }

    private static void requireObject(JsonNode node, String context) {
        if (node == null || !node.isObject()) {
            throw invalid(context + " must be an object");
        }
    }

    private static String requiredText(JsonNode parent, String field, String context) {
        String value = optionalText(parent, field, context);
        if (value == null || value.isBlank()) {
            throw invalid(context + "." + field + " must be a non-blank string");
        }
        return value;
    }

    private static String optionalText(JsonNode parent, String field, String context) {
        JsonNode value = parent.get(field);
        if (value == null || value.isNull()) return null;
        if (!value.isTextual()) throw invalid(context + "." + field + " must be a string");
        return value.textValue();
    }

    private static Boolean optionalBoolean(JsonNode parent, String field, String context) {
        JsonNode value = parent.get(field);
        if (value == null || value.isNull()) return null;
        if (!value.isBoolean()) throw invalid(context + "." + field + " must be a boolean");
        return value.booleanValue();
    }

    private static Long optionalLong(JsonNode parent, String field, String context) {
        JsonNode value = parent.get(field);
        if (value == null || value.isNull()) return null;
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw invalid(context + "." + field + " must be an integer in the signed 64-bit range");
        }
        return value.longValue();
    }

    private static List<String> optionalTextList(JsonNode parent, String field, String context) {
        JsonNode value = parent.get(field);
        if (value == null || value.isNull()) return List.of();
        if (!value.isArray()) throw invalid(context + "." + field + " must be an array");
        List<String> values = new ArrayList<>(value.size());
        for (int i = 0; i < value.size(); i++) {
            JsonNode item = value.get(i);
            if (!item.isTextual() || item.textValue().isBlank()) {
                throw invalid(context + "." + field + "[" + i + "] must be a non-blank string");
            }
            values.add(item.textValue());
        }
        return List.copyOf(values);
    }

    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message);
    }
}
