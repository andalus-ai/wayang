package tech.kayys.wayang.generator.spi;

/** Cooperative cancellation signal. Providers must check it between bounded units of work. */
@FunctionalInterface
public interface CancellationToken {
    CancellationToken NONE = () -> false;

    boolean isCancellationRequested();
}
