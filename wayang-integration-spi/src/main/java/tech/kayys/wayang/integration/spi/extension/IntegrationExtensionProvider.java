package tech.kayys.wayang.integration.spi.extension;

/**
 * Trusted, application-installed extension contribution.
 *
 * <p>Providers are discovered only from an administrator-controlled class path or explicit
 * wiring. Workflow definitions must never name Java classes, packages, Maven coordinates,
 * or class loaders. Implementations execute in-process and therefore require trusted code
 * provenance; this SPI does not claim sandbox isolation.</p>
 */
public interface IntegrationExtensionProvider {
    IntegrationExtensionDescriptor descriptor();
}
