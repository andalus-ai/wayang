package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import io.grpc.Status;
import tech.kayys.wayang.api.ApiException;

class WayangGrpcErrorMappingCompatibilityTest {

    @Test
    void mapsLegacyApiCodesToStableGrpcStatuses() {
        assertStatus(ApiException.Code.BAD_REQUEST, Status.Code.INVALID_ARGUMENT);
        assertStatus(ApiException.Code.VALIDATION_FAILED, Status.Code.INVALID_ARGUMENT);
        assertStatus(ApiException.Code.UNAUTHORIZED, Status.Code.UNAUTHENTICATED);
        assertStatus(ApiException.Code.FORBIDDEN, Status.Code.PERMISSION_DENIED);
        assertStatus(ApiException.Code.NOT_FOUND, Status.Code.NOT_FOUND);
        assertStatus(ApiException.Code.CONFLICT, Status.Code.FAILED_PRECONDITION);
        assertStatus(ApiException.Code.TOO_MANY_REQUESTS, Status.Code.RESOURCE_EXHAUSTED);
        assertStatus(ApiException.Code.UNAVAILABLE, Status.Code.UNAVAILABLE);
        assertStatus(ApiException.Code.INTERNAL, Status.Code.INTERNAL);
    }

    @Test
    void preservesExistingDescriptionForGrpcClients() {
        RuntimeException mapped = WayangGrpcService.status(
                new ApiException(ApiException.Code.CONFLICT, "Run version changed"));

        Status status = Status.fromThrowable(mapped);
        assertEquals(Status.Code.FAILED_PRECONDITION, status.getCode());
        assertEquals("Run version changed", status.getDescription());
    }

    private static void assertStatus(ApiException.Code source, Status.Code expected) {
        RuntimeException mapped = WayangGrpcService.status(new ApiException(source, "compatibility test"));
        assertEquals(expected, Status.fromThrowable(mapped).getCode(), source.name());
    }
}
