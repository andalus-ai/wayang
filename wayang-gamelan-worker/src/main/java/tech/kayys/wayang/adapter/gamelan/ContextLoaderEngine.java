package tech.kayys.wayang.adapter.gamelan;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Objects;

import tech.kayys.wayang.embed.ReleaseEngine;

/**
 * Runs every call of a {@link ReleaseEngine} with a fixed thread context class loader.
 *
 * <p>The release's HTTP service and its triggers call the engine from threads of their own. With the Gamelan engine embedded in the same JVM, those
 * calls reach code that reads the Quarkus configuration through the context class loader ({@code ConfigProvider.getConfig()}), and on a thread
 * Quarkus did not create that fails with "No configuration is available for this class loader". Pinning the loader the application was started
 * with, for the length of each call and restoring the thread's own afterwards, makes those calls work from any thread.
 */
public final class ContextLoaderEngine {
    private ContextLoaderEngine() {
    }

    public static ReleaseEngine pin(ReleaseEngine inner, ClassLoader loader) {
        Objects.requireNonNull(inner, "engine");
        Objects.requireNonNull(loader, "loader");
        return (ReleaseEngine) Proxy.newProxyInstance(ReleaseEngine.class.getClassLoader(), new Class<?>[] {ReleaseEngine.class}, (proxy, method, args) -> {
            Thread thread = Thread.currentThread();
            ClassLoader own = thread.getContextClassLoader();
            thread.setContextClassLoader(loader);
            try {
                return method.invoke(inner, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            } finally {
                thread.setContextClassLoader(own);
            }
        });
    }
}
