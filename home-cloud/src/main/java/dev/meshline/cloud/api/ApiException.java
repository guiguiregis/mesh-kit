package dev.meshline.cloud.api;

import org.springframework.http.HttpStatus;

public final class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String type;
    private final String title;

    private ApiException(HttpStatus status, String type, String title, String detail) {
        super(detail);
        this.status = status;
        this.type = type;
        this.title = title;
    }

    public HttpStatus status() {
        return status;
    }

    public String type() {
        return type;
    }

    public String title() {
        return title;
    }

    public static ApiException validation(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, "urn:meshline:problem:validation", "Invalid request", detail);
    }

    public static ApiException notFound(String detail) {
        return new ApiException(HttpStatus.NOT_FOUND, "urn:meshline:problem:not-found", "Not found", detail);
    }

    public static ApiException conflict(String type, String title, String detail) {
        return new ApiException(HttpStatus.CONFLICT, type, title, detail);
    }

    public static ApiException state(String detail) {
        return conflict("urn:meshline:problem:invalid-state", "Invalid state", detail);
    }

    public static ApiException precondition(String detail) {
        return new ApiException(HttpStatus.PRECONDITION_FAILED, "urn:meshline:problem:precondition", "Precondition failed", detail);
    }

    public static ApiException payloadTooLarge() {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "urn:meshline:problem:payload-too-large", "Payload too large",
                "Request body must be 64KB or smaller");
    }
}
