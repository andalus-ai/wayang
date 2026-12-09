package tech.kayys.wayang.api.definition;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;

/** Immutable registry; each definition apiVersion must have exactly one trusted owner. */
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
        return fromProviders(providers);
    }

    public DefinitionRequirementExtractor require(String apiVersion) {
        DefinitionRequirementExtractor extractor = byApiVersion.get(apiVersion);
        if (extractor == null) {
            throw new IllegalArgumentException("No trusted domain requirement extractor is installed for definition type '" + apiVersion + "'");
        }
        return extractor;
    }
}
