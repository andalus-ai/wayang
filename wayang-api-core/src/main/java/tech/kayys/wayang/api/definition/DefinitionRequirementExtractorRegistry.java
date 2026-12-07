package tech.kayys.wayang.api.definition;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;

/**
 * Immutable registry for domain-owned definition requirement extraction.
 * Exactly one trusted extractor must own each apiVersion used in a release.
 */
public final class DefinitionRequirementExtractorRegistry {
    private final Map<String, DefinitionRequirementExtractor> byApiVersion;

    private DefinitionRequirementExtractorRegistry(List<? extends DefinitionRequirementExtractorProvider> providers) {
        Map<String, DefinitionRequirementExtractor> indexed = new LinkedHashMap<>();
        var providerIds = new LinkedHashSet<String>();
        for (var provider : providers) {
            Objects.requireNonNull(provider, "extractor provider");
            if (provider.id() == null || provider.id().isBlank()) {
                throw new IllegalStateException("Definition requirement extractor provider id must not be blank");
            }
            if (!providerIds.add(provider.id())) {
                throw new IllegalStateException("Duplicate definition requirement extractor provider id '" + provider.id() + "'");
            }
            List<DefinitionRequirementExtractor> extractors = provider.extractors();
            if (extractors == null) {
                throw new IllegalStateException("Definition requirement extractor provider '" + provider.id() + "' returned null");
            }
            for (var extractor : extractors) {
                Objects.requireNonNull(extractor, "definition requirement extractor");
                String apiVersion = extractor.apiVersion();
                if (apiVersion == null || apiVersion.isBlank()) {
                    throw new IllegalStateException("Definition requirement extractor apiVersion must not be blank");
                }
                if (indexed.putIfAbsent(apiVersion, extractor) != null) {
                    throw new IllegalStateException("Multiple trusted extractors claim definition apiVersion '" + apiVersion + "'");
                }
            }
        }
        byApiVersion = Map.copyOf(indexed);
    }

    public static DefinitionRequirementExtractorRegistry fromProviders(
            List<? extends DefinitionRequirementExtractorProvider> providers) {
        return new DefinitionRequirementExtractorRegistry(List.copyOf(providers));
    }

    public static DefinitionRequirementExtractorRegistry load() {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        return load(loader == null ? DefinitionRequirementExtractorRegistry.class.getClassLoader() : loader);
    }

    public static DefinitionRequirementExtractorRegistry load(ClassLoader loader) {
        List<DefinitionRequirementExtractorProvider> providers = new ArrayList<>();
        ServiceLoader.load(DefinitionRequirementExtractorProvider.class, Objects.requireNonNull(loader, "classLoader"))
                .forEach(providers::add);
        providers.add(builtins());
        return fromProviders(providers);
    }

    public DefinitionRequirementExtractor require(String apiVersion) {
        DefinitionRequirementExtractor extractor = byApiVersion.get(apiVersion);
        if (extractor == null) {
            throw new IllegalArgumentException("No trusted domain requirement extractor is installed for definition type '" + apiVersion + "'");
        }
        return extractor;
    }

    /** Built-in extractors explicitly own each current Wayang document family. */
    public static DefinitionRequirementExtractorProvider builtins() {
        return new DefinitionRequirementExtractorProvider() {
            @Override public String id() { return "wayang.builtin-definition-extractors"; }
            @Override public List<DefinitionRequirementExtractor> extractors() {
                return List.of(
                        structured("wayang.process/v1", true),
                        structured("wayang.decision/v1", false),
                        structured("wayang.agent/v1", false),
                        structured("wayang.integration.pipeline/v1", false),
                        structured("wayang.skill/v1", false));
            }
        };
    }

    private static DefinitionRequirementExtractor structured(String apiVersion, boolean legacyProcess) {
        return new DefinitionRequirementExtractor() {
            @Override public String apiVersion() { return apiVersion; }
            @Override public Extraction extract(Map<String, Object> document) {
                List<NodeReference> result = new ArrayList<>();
                collect(document.get("nodes"), result, false, true);
                collect(document.get("elements"), result, legacyProcess, legacyProcess);
                return new Extraction(result);
            }
            private void collect(Object raw, List<NodeReference> result, boolean acceptLegacyType, boolean strict) {
                if (raw == null) return;
                if (!(raw instanceof List<?> values)) {
                    if (strict) throw new IllegalArgumentException("Definition '" + apiVersion + "' node collection must be an array");
                    return;
                }
                for (Object item : values) {
                    if (!(item instanceof Map<?, ?> node)) {
                        if (strict) throw new IllegalArgumentException("Definition '" + apiVersion + "' node entry must be an object");
                        continue;
                    }
                    Object typeId = node.get("typeId");
                    Object legacyType = acceptLegacyType ? node.get("type") : null;
                    if (typeId instanceof String id && !id.isBlank()) result.add(new NodeReference(id, null));
                    else if (legacyType instanceof String type && !type.isBlank()) result.add(new NodeReference(null, type));
                    else if (typeId != null || legacyType != null || (acceptLegacyType && strict)) {
                        throw new IllegalArgumentException("Definition '" + apiVersion + "' contains an invalid node identifier");
                    }
                }
            }
        };
    }
}
