package tech.kayys.wayang.rest.compat;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;

/**
 * A Jackson 2 {@link ObjectMapper} bean. Quarkus 4 serves REST with Jackson 3 ({@code tools.jackson}) and no longer provides the Jackson 2
 * bean, but the Gamelan modules on this server's classpath (for example {@code GrpcMapper}) still inject
 * {@code com.fasterxml.jackson.databind.ObjectMapper}. This bridge satisfies them; remove it when Gamelan moves to Jackson 3.
 * {@link DefaultBean}: an application or extension that provides its own Jackson 2 mapper wins.
 */
@ApplicationScoped
public class LegacyJacksonProducer {

    @Produces
    @DefaultBean
    @ApplicationScoped
    ObjectMapper legacyObjectMapper() {
        return new ObjectMapper().findAndRegisterModules()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }
}
