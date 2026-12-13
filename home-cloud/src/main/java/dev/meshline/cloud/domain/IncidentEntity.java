package dev.meshline.cloud.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "incidents")
public class IncidentEntity {
    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID brokerId;

    @Column(nullable = false, length = 64)
    private String queueName;

    @Column(nullable = false, length = 160)
    private String title;

    @Column(nullable = false, length = 800)
    private String detail;

    @Column(nullable = false, length = 400)
    private String impact;

    @Column(nullable = false, unique = true)
    private long sequence;

    @Column(nullable = false)
    private Instant openedAt;

    private Instant acknowledgedAt;

    @Column(length = 500)
    private String acknowledgement;

    @Version
    private long version;

    protected IncidentEntity() {
    }

    public static IncidentEntity open(
            UUID id,
            UUID brokerId,
            String queueName,
            String title,
            String detail,
            String impact,
            long sequence,
            Instant openedAt) {
        IncidentEntity incident = new IncidentEntity();
        incident.id = id;
        incident.brokerId = brokerId;
        incident.queueName = queueName;
        incident.title = title;
        incident.detail = detail;
        incident.impact = impact;
        incident.sequence = sequence;
        incident.openedAt = openedAt;
        return incident;
    }

    public UUID getId() { return id; }
    public UUID getBrokerId() { return brokerId; }
    public String getQueueName() { return queueName; }
    public String getTitle() { return title; }
    public String getDetail() { return detail; }
    public String getImpact() { return impact; }
    public long getSequence() { return sequence; }
    public Instant getOpenedAt() { return openedAt; }
    public Instant getAcknowledgedAt() { return acknowledgedAt; }
    public String getAcknowledgement() { return acknowledgement; }
    public long getVersion() { return version; }
    public boolean isOpen() { return acknowledgedAt == null; }

    public void acknowledge(String note, Instant when) {
        this.acknowledgement = note;
        this.acknowledgedAt = when;
    }
}
