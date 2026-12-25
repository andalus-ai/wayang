package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import jakarta.ws.rs.core.Response;
import tech.kayys.wayang.api.ApiException;

class ApiExceptionMapperCompatibilityTest {

    @Test
    void preservesLegacyStatusAndJsonBody() {
        ApiException exception = new ApiException(
                ApiException.Code.VALIDATION_FAILED,
                "Definition is invalid",
                List.of("name is required", "version is unsupported"));

        Response response = new ApiExceptionMapper().toResponse(exception);

        assertEquals(422, response.getStatus());
        assertEquals("application/json", response.getMediaType().toString());
        Map<?, ?> body = assertInstanceOf(Map.class, response.getEntity());
        assertEquals("VALIDATION_FAILED", body.get("code"));
        assertEquals("Definition is invalid", body.get("message"));
        assertEquals(List.of("name is required", "version is unsupported"), body.get("details"));
    }

    @Test
    void mapsLegacyNotFoundCodeToItsExistingHttpStatus() {
        Response response = new ApiExceptionMapper().toResponse(ApiException.notFound("Project"));

        assertEquals(404, response.getStatus());
        Map<?, ?> body = assertInstanceOf(Map.class, response.getEntity());
        assertEquals("NOT_FOUND", body.get("code"));
        assertEquals("Project not found", body.get("message"));
        assertEquals(List.of(), body.get("details"));
    }
}
