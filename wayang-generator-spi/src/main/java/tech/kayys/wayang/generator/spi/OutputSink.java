package tech.kayys.wayang.generator.spi;

import java.io.IOException;
import java.io.InputStream;

/** Host-controlled staging writer. Providers can write only outputs present in their validated plan. */
@FunctionalInterface
public interface OutputSink {
    OutputReceipt write(PlannedOutput output, InputStream content) throws IOException;
}
