package tech.kayys.wayang.generator.spi;

import java.io.IOException;
import java.io.InputStream;

/**
 * Host-controlled staging writer.
 *
 * <p>The host implementation must accept only the exact planned output declaration,
 * enforce byte/file quotas while streaming, reject duplicate writes and unsafe paths,
 * and return a receipt calculated from the bytes actually persisted.</p>
 */
@FunctionalInterface
public interface OutputSink {
    OutputReceipt write(PlannedOutput output, InputStream content) throws IOException;
}
