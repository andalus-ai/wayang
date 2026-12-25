package tech.kayys.wayang.rest;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import tech.kayys.wayang.connectors.Connectors;
import tech.kayys.wayang.runtime.ServiceHandler;

/**
 * Built-in connectors for service tasks. The HTTP connector refuses private/loopback/link-local targets unless
 * the operator opts in:
 * <pre>
 * wayang.connectors.http.allow-private=false        # true only for dev / trusted in-cluster use
 * wayang.connectors.http.allowed-hosts=billing.internal,erp.internal
 * </pre>
 */
@ApplicationScoped
public class ConnectorsConfig {

    @ConfigProperty(name = "wayang.connectors.http.allow-private", defaultValue = "false")
    boolean allowPrivate;
    @ConfigProperty(name = "wayang.connectors.http.allowed-hosts")
    Optional<List<String>> allowedHosts;

    private static tech.kayys.wayang.runtime.Extensions extensions() {
        return tech.kayys.wayang.runtime.Extensions.load(tech.kayys.wayang.runtime.Profile.fromEnvironment());
    }

    private volatile Map<String, ServiceHandler.Connector> all;

    private volatile Map<String, tech.kayys.wayang.runtime.Poller> pollers;

    public Map<String, tech.kayys.wayang.runtime.Poller> pollers() {
        Map<String, tech.kayys.wayang.runtime.Poller> p = pollers;
        if (p == null) {
            p = pollers = Connectors.pollers(new tech.kayys.wayang.connectors.UrlGuard(allowPrivate, Set.copyOf(allowedHosts.orElse(List.of()))), extensions());
        }
        return p;
    }

    public Map<String, tech.kayys.wayang.runtime.WebhookProvider> webhookProviders() {
        return Connectors.webhookProviders(extensions());
    }

    /** Every registered connector as a tool type, with the metadata Wayang and the extensions contribute. */
    public java.util.List<tech.kayys.wayang.runtime.ToolType> toolTypes() {
        return Connectors.toolTypes(all(), extensions());
    }

    private Map<String, ServiceHandler.Connector> run;

    /**
     * What runs execute: every connector plus {@code approval-link}, which mints signed approval links for the run's own approval. It is kept out of
     * {@link #all()} so it is never listed as a tool an agent can be given.
     */
    public synchronized Map<String, ServiceHandler.Connector> runConnectors() {
        if (run == null) {
            Map<String, ServiceHandler.Connector> m = new java.util.LinkedHashMap<>(all());
            m.put(tech.kayys.wayang.embed.ApprovalLinks.NAME, tech.kayys.wayang.embed.ApprovalLinks.connector(java.time.Clock.systemUTC()));
            run = java.util.Collections.unmodifiableMap(m);
        }
        return run;
    }

    public Map<String, ServiceHandler.Connector> all() {
        Map<String, ServiceHandler.Connector> a = all;
        if (a == null) {
            a = all = Connectors.defaults(new tech.kayys.wayang.connectors.UrlGuard(allowPrivate, Set.copyOf(allowedHosts.orElse(List.of()))), extensions());
        }
        return a;
    }
}
