package tech.kayys.wayang.generator.host.sandbox;

import java.io.IOException;

/**
 * Trusted platform boundary for creating an isolated provider session.
 *
 * <p>There is deliberately no default implementation. If no configured launcher can
 * provide and attest the requested OS/container controls, generation must fail closed.</p>
 */
@FunctionalInterface
public interface SandboxLauncher {
    SandboxSession launch(SandboxLaunchRequest request) throws IOException;
}
