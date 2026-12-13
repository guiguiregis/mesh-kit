package dev.meshline.cloud.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class RequestGuard extends OncePerRequestFilter {
    public static final int MAX_BODY = 65_536;
    private final ObjectMapper mapper;

    public RequestGuard(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        boolean supported = path.equals("/api/v1") || path.startsWith("/api/v1/");
        if (path.startsWith("/api/") && !supported) {
            write(response, HttpStatus.NOT_FOUND, "urn:meshline:problem:unsupported-version", "Unsupported version",
                    "This service implements /api/v1 only.");
            return;
        }
        long length = request.getContentLengthLong();
        if (length > MAX_BODY) {
            write(response, HttpStatus.PAYLOAD_TOO_LARGE, "urn:meshline:problem:payload-too-large", "Payload too large",
                    "Request body must be 64KB or smaller");
            return;
        }
        response.setHeader("API-Version", "1");
        chain.doFilter(request, response);
    }

    private void write(HttpServletResponse response, HttpStatus status, String type, String title, String detail) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(type));
        problem.setTitle(title);
        response.setStatus(status.value());
        response.setContentType("application/problem+json");
        response.getWriter().write(mapper.writeValueAsString(problem));
    }

    public static <T> T parse(ObjectMapper mapper, Validator validator, String raw, Class<T> type) {
        String body = raw == null ? "" : raw;
        T value;
        try {
            value = mapper.readValue(body.isBlank() ? "{}" : body, type);
        } catch (IOException ex) {
            throw ApiException.validation("Request body is not valid JSON");
        }
        Set<ConstraintViolation<T>> violations = validator.validate(value);
        if (!violations.isEmpty()) {
            String message = violations.stream()
                    .map(violation -> violation.getPropertyPath() + " " + violation.getMessage())
                    .collect(Collectors.joining("; "));
            throw ApiException.validation(message);
        }
        return value;
    }
}
