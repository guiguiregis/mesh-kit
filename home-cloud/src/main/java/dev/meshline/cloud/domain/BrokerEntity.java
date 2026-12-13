package dev.meshline.cloud.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "brokers", uniqueConstraints = @UniqueConstraint(columnNames = {"meshId", "name"}))
public class BrokerEntity {
    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID meshId;

    @Column(nullable = false, length = 64)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private Provider provider;

    @Column(nullable = false, length = 64)
    private String region;

    @Column(nullable = false, length = 32)
    private String plan;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private DesiredState desiredState;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ActualState actualState;

    @Column(length = 400)
    private String statusMessage;

    @Column(length = 160)
    private String placementResourceId;

    @Column(length = 8000)
    private String placementManifest;

    @Column(nullable = false, unique = true)
    private long sequence;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected BrokerEntity() {
    }

    public static BrokerEntity create(
            UUID id,
            UUID meshId,
            String name,
            Provider provider,
            String region,
            String plan,
            DesiredState desired,
            ActualState actual,
            long sequence,
            Instant now) {
        BrokerEntity broker = new BrokerEntity();
        broker.id = id;
        broker.meshId = meshId;
        broker.name = name;
        broker.provider = provider;
        broker.region = region;
        broker.plan = plan;
        broker.desiredState = desired;
        broker.actualState = actual;
        broker.sequence = sequence;
        broker.createdAt = now;
        broker.updatedAt = now;
        return broker;
    }

    public UUID getId() { return id; }
    public UUID getMeshId() { return meshId; }
    public String getName() { return name; }
    public Provider getProvider() { return provider; }
    public String getRegion() { return region; }
    public String getPlan() { return plan; }
    public DesiredState getDesiredState() { return desiredState; }
    public ActualState getActualState() { return actualState; }
    public String getStatusMessage() { return statusMessage; }
    public String getPlacementResourceId() { return placementResourceId; }
    public String getPlacementManifest() { return placementManifest; }
    public long getSequence() { return sequence; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getVersion() { return version; }

    public void setDesiredState(DesiredState desiredState) { this.desiredState = desiredState; }
    public void setActualState(ActualState actualState) { this.actualState = actualState; }
    public void setStatusMessage(String statusMessage) { this.statusMessage = statusMessage; }
    public void setPlacementResourceId(String placementResourceId) { this.placementResourceId = placementResourceId; }
    public void setPlacementManifest(String placementManifest) { this.placementManifest = placementManifest; }
    public void touch(Instant now) { this.updatedAt = now; }
}
