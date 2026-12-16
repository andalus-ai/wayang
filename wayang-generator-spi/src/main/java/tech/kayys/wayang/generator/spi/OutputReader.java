package tech.kayys.wayang.generator.spi;

import java.io.IOException;
import java.io.InputStream;

/** Read-only access to outputs emitted in the current staging generation. */
@FunctionalInterface
public interface OutputReader {
    InputStream open(OutputReceipt output) throws IOException;
}
