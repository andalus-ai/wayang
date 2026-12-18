package tech.kayys.wayang.generator.host.sandbox;

/** Sanitized process termination result; raw environment and command lines are never exposed. */
public record SandboxExit(int exitCode, boolean timedOut, boolean terminated, boolean killed) {
    public SandboxExit {
        if (killed && !terminated) {
            throw new IllegalArgumentException("A killed sandbox must also be terminated");
        }
        if (timedOut && !terminated) {
            throw new IllegalArgumentException("A timed-out sandbox must be terminated");
        }
    }

    public boolean successful() {
        return exitCode == 0 && !timedOut && !terminated;
    }
}
