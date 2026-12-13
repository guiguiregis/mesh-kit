package dev.meshline.cloud.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.util.UUID;

@Entity
@Table(name = "queues", uniqueConstraints = @UniqueConstraint(columnNames = {"brokerId", "name"}))
public class QueueEntity {
    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID brokerId;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(nullable = false)
    private int maxDeliveries;

    @Column(name = "topic_filter", nullable = false, length = 255)
    private String filter;

    protected QueueEntity() {
    }

    public static QueueEntity create(UUID id, UUID brokerId, String name, int maxDeliveries, String filter) {
        QueueEntity queue = new QueueEntity();
        queue.id = id;
        queue.brokerId = brokerId;
        queue.name = name;
        queue.maxDeliveries = maxDeliveries;
        queue.filter = filter;
        return queue;
    }

    public UUID getId() { return id; }
    public UUID getBrokerId() { return brokerId; }
    public String getName() { return name; }
    public int getMaxDeliveries() { return maxDeliveries; }
    public String getFilter() { return filter; }

    public void setFilter(String filter) { this.filter = filter; }
}
