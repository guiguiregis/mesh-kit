package dev.meshline.cloud.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "idempotency_keys")
public class IdempotencyEntity {
    @Id
    @Column(name = "idempotency_key", length = 128)
    private String key;

    @Column(nullable = false, length = 64)
    private String fingerprint;

    @Column(nullable = false)
    private int statusCode;

    @Lob
    @Column(nullable = false)
    private String body;

    @Column(length = 200)
    private String location;

    @Column(nullable = false)
    private Instant createdAt;

    protected IdempotencyEntity() {
    }

    public static IdempotencyEntity record(String key, String fingerprint, int statusCode, String body, String location, Instant createdAt) {
        IdempotencyEntity row = new IdempotencyEntity();
        row.key = key;
        row.fingerprint = fingerprint;
        row.statusCode = statusCode;
        row.body = body;
        row.location = location;
        row.createdAt = createdAt;
        return row;
    }

    public String getKey() { return key; }
    public String getFingerprint() { return fingerprint; }
    public int getStatusCode() { return statusCode; }
    public String getBody() { return body; }
    public String getLocation() { return location; }
}
