package tech.kayys.wayang.integration.egress;

import java.util.concurrent.CompletionStage;

/** DNS abstraction. Implementations must return the complete answer set and its effective TTL. */
@FunctionalInterface
public interface DnsAddressResolver {
    CompletionStage<AddressResolution> resolve(String normalizedHostname);
}