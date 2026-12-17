package tech.kayys.wayang.generator.spi;

/**
 * Build-time model-to-source provider contract.
 *
 * <p>Implementations are discovered by a future host through {@link java.util.ServiceLoader}.
 * The verified package manifest remains authoritative for capabilities, dependencies, output
 * allowlists and permissions; this runtime identity must match that manifest.</p>
 *
 * <p>Implementations must be deterministic for identical model, target, configuration, locked
 * dependencies and provider version. They must not mutate source files, resolve secrets, publish
 * releases, access arbitrary project paths or assume that in-process execution is a sandbox.</p>
 */
public interface GeneratorProvider {
    ProviderIdentity identity();

    SupportReport supports(GenerationRequest request) throws GeneratorProviderException;

    ProviderPlan plan(GenerationRequest request) throws GeneratorProviderException;

    GenerationReport generate(ProviderPlan plan, GenerationContext context)
            throws GeneratorProviderException;

    ValidationReport validate(ProviderPlan plan, GenerationReport generated, ValidationContext context)
            throws GeneratorProviderException;
}
