package dev.meshline.cloud.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.meshline.cloud.api.ApiException;
import dev.meshline.cloud.domain.IdempotencyEntity;
import dev.meshline.cloud.domain.IdempotencyRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

@Service
public class IdempotencyService {
    private final Executor executor;
    private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();

    public IdempotencyService(Executor executor) {
        this.executor = executor;
    }

    public ResponseEntity<JsonNode> run(String key, String method, String path, String raw, Supplier<ResponseEntity<?>> work) {
        if (key == null || key.isBlank() || key.length() > 128 || key.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.validation("Idempotency-Key is required, at most 128 characters, and cannot contain control characters");
        }
        String fingerprint = fingerprint(method, path, raw == null ? "" : raw);
        Object lock = locks.computeIfAbsent(key, ignored -> new Object());
        synchronized (lock) {
            return executor.execute(key, fingerprint, work);
        }
    }

    static String fingerprint(String method, String path, String body) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((method + "\n" + path + "\n" + body).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    @Service
    public static class Executor {
        private final IdempotencyRepository repository;
        private final ObjectMapper mapper;

        public Executor(IdempotencyRepository repository, ObjectMapper mapper) {
            this.repository = repository;
            this.mapper = mapper;
        }

        @Transactional
        public ResponseEntity<JsonNode> execute(String key, String fingerprint, Supplier<ResponseEntity<?>> work) {
            return repository.findById(key)
                    .map(existing -> replay(existing, fingerprint))
                    .orElseGet(() -> firstTime(key, fingerprint, work));
        }

        private ResponseEntity<JsonNode> replay(IdempotencyEntity existing, String fingerprint) {
            if (!existing.getFingerprint().equals(fingerprint)) {
                throw ApiException.conflict(
                        "urn:meshline:problem:idempotency-mismatch",
                        "Idempotency key already used",
                        "This Idempotency-Key was used for a different request. Send a new key for a new operation.");
            }
            try {
                JsonNode body = mapper.readTree(existing.getBody());
                ResponseEntity.BodyBuilder builder = ResponseEntity.status(existing.getStatusCode())
                        .header("Idempotent-Replayed", "true");
                if (existing.getLocation() != null) {
                    builder.location(URI.create(existing.getLocation()));
                }
                return builder.body(body);
            } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
                throw new IllegalStateException("stored idempotent response is not JSON", ex);
            }
        }

        private ResponseEntity<JsonNode> firstTime(String key, String fingerprint, Supplier<ResponseEntity<?>> work) {
            ResponseEntity<?> response = work.get();
            JsonNode tree = mapper.valueToTree(response.getBody());
            if (response.getStatusCode().is2xxSuccessful()) {
                URI location = response.getHeaders().getLocation();
                repository.save(IdempotencyEntity.record(
                        key,
                        fingerprint,
                        response.getStatusCode().value(),
                        tree.toString(),
                        location == null ? null : location.toString(),
                        Instant.now()));
            }
            ResponseEntity.BodyBuilder builder = ResponseEntity.status(response.getStatusCode());
            if (response.getHeaders().getLocation() != null) {
                builder.location(response.getHeaders().getLocation());
            }
            return builder.body(tree);
        }
    }
}
