package tech.kayys.wayang.generator.spi;

/** Checked provider failure; hosts should map this to a bounded diagnostic without leaking internals. */
public class GeneratorProviderException extends Exception {
    public GeneratorProviderException(String message) {
        super(message);
    }

    public GeneratorProviderException(String message, Throwable cause) {
        super(message, cause);
    }
}
