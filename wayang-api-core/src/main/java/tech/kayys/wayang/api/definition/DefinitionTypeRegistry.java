package tech.kayys.wayang.api.definition;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * Immutable registry of built-in and extension-contributed definition types.
 *
 * <p>The legacy {@link DefinitionKind} enum remains available as a compatibility
 * vocabulary. New extension types are addressed by canonical apiVersion and
 * do not require adding enum constants. Persistence and REST adapters expose
 * both surfaces.</p>
 */
public final class DefinitionTypeRegistry {

    private final Map<String, DefinitionTypeDescriptor> byApiVersion;
    private final Map<DefinitionKind, DefinitionTypeDescriptor> byLegacyKind;

    private DefinitionTypeRegistry(List<DefinitionTypeDescriptor> descriptors) {
        Map<String, DefinitionTypeDescriptor> versions = new LinkedHashMap<>();
        Map<DefinitionKind, DefinitionTypeDescriptor> legacy = new LinkedHashMap<>();
        for (DefinitionTypeDescriptor descriptor : descriptors) {
            DefinitionTypeDescriptor previous = versions.putIfAbsent(descriptor.apiVersion(), descriptor);
            if (previous != null) {
                throw new IllegalStateException("Duplicate definition apiVersion '" + descriptor.apiVersion() + "'");
            }
            if (descriptor.legacyKind() != null) {
                DefinitionTypeDescriptor old = legacy.putIfAbsent(descriptor.legacyKind(), descriptor);
                if (old != null) {
                    throw new IllegalStateException("Multiple definition types map to legacy kind '" + descriptor.legacyKind() + "'");
                }
            }
        }
        this.byApiVersion = Collections.unmodifiableMap(new LinkedHashMap<>(versions));
        this.byLegacyKind = Collections.unmodifiableMap(new LinkedHashMap<>(legacy));
    }

    /** Registry containing the stable built-in document types only. */
    public static DefinitionTypeRegistry builtins() {
        return new DefinitionTypeRegistry(builtInTypes());
    }

    /** Builds a registry from built-ins plus explicit contributions (useful for embedding and tests). */
    public static DefinitionTypeRegistry withDescriptors(List<DefinitionTypeDescriptor> contributed) {
        List<DefinitionTypeDescriptor> all = new ArrayList<>(builtInTypes());
        all.addAll(contributed);
        return new DefinitionTypeRegistry(all);
    }

    /** Loads providers from the thread context class loader. */
    public static DefinitionTypeRegistry load() {
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        return load(context == null ? DefinitionTypeRegistry.class.getClassLoader() : context);
    }

    /** Loads providers from the supplied class loader and rejects all collisions. */
    public static DefinitionTypeRegistry load(ClassLoader classLoader) {
        List<DefinitionTypeDescriptor> all = new ArrayList<>(builtInTypes());
        Set<String> providerIds = new LinkedHashSet<>();
        ServiceLoader.load(DefinitionTypeProvider.class, classLoader).forEach(provider -> {
            if (provider.id() == null || provider.id().isBlank()) {
                throw new IllegalStateException("Definition type provider id must not be blank");
            }
            if (!providerIds.add(provider.id())) {
                throw new IllegalStateException("Duplicate definition type provider id '" + provider.id() + "'");
            }
            List<DefinitionTypeDescriptor> contributed = provider.definitionTypes();
            if (contributed == null) {
                throw new IllegalStateException("Definition type provider '" + provider.id() + "' returned null");
            }
            all.addAll(contributed);
        });
        return new DefinitionTypeRegistry(all);
    }

    public Optional<DefinitionTypeDescriptor> find(String apiVersion) {
        return Optional.ofNullable(byApiVersion.get(apiVersion));
    }

    public Optional<DefinitionTypeDescriptor> find(DefinitionKind legacyKind) {
        return Optional.ofNullable(byLegacyKind.get(legacyKind));
    }

    public DefinitionTypeDescriptor require(String apiVersion) {
        return find(apiVersion).orElseThrow(() ->
                new IllegalArgumentException("Unsupported definition apiVersion '" + apiVersion + "'"));
    }

    public List<String> validate(String apiVersion, Map<String, Object> document) {
        return require(apiVersion).validate(document);
    }

    public List<DefinitionTypeDescriptor> descriptors() {
        return List.copyOf(byApiVersion.values());
    }

    private static List<DefinitionTypeDescriptor> builtInTypes() {
        Map<String, Object> objectSchema = Map.of("type", "object");
        return List.of(
                new DefinitionTypeDescriptor("wayang.process/v1", "Process", DefinitionKind.PROCESS, objectSchema,
                        List.of(), List.of("wayang.bpmn")),
                new DefinitionTypeDescriptor("wayang.decision/v1", "Decision", DefinitionKind.DECISION, objectSchema,
                        List.of(), List.of("wayang.dmn")),
                new DefinitionTypeDescriptor("wayang.agent/v1", "Agent", DefinitionKind.AGENT, objectSchema,
                        List.of(), List.of("andalus.agent")),
                new DefinitionTypeDescriptor("wayang.integration.pipeline/v1", "Pipeline", DefinitionKind.PIPELINE,
                        objectSchema, List.of(), List.of("wayang.integration")),
                new DefinitionTypeDescriptor("wayang.skill/v1", "Skill", DefinitionKind.SKILL, objectSchema, List.of(), List.of()));
    }
}
