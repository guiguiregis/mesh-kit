package dev.meshline.cloud.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "operations")
public class OperationEntity {
    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID brokerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private OperationKind kind;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private OperationStatus status;

    @Column(nullable = false, length = 40)
    private String phase;

    @Column(nullable = false)
    private int progress;

    @Column(length = 500)
    private String error;

    @Column(nullable = false, unique = true)
    private long sequence;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    protected OperationEntity() {
    }

    public static OperationEntity accept(UUID id, UUID brokerId, OperationKind kind, long sequence, Instant now) {
        OperationEntity operation = new OperationEntity();
        operation.id = id;
        operation.brokerId = brokerId;
        operation.kind = kind;
        operation.status = OperationStatus.ACCEPTED;
        operation.phase = "accepted";
        operation.progress = 5;
        operation.sequence = sequence;
        operation.createdAt = now;
        operation.updatedAt = now;
        return operation;
    }

    public UUID getId() { return id; }
    public UUID getBrokerId() { return brokerId; }
    public OperationKind getKind() { return kind; }
    public OperationStatus getStatus() { return status; }
    public String getPhase() { return phase; }
    public int getProgress() { return progress; }
    public String getError() { return error; }
    public long getSequence() { return sequence; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setStatus(OperationStatus status) { this.status = status; }
    public void setPhase(String phase) { this.phase = phase; }
    public void setProgress(int progress) { this.progress = progress; }
    public void setError(String error) { this.error = error; }
    public void touch(Instant now) { this.updatedAt = now; }
}
