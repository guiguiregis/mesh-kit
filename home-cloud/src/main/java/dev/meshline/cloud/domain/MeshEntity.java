package dev.meshline.cloud.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "meshes")
public class MeshEntity {
    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 64)
    private String name;

    @Column(nullable = false, length = 400)
    private String description;

    @Column(nullable = false, length = 32)
    private String environment;

    @Column(nullable = false, unique = true)
    private long sequence;

    @Column(nullable = false)
    private Instant createdAt;

    protected MeshEntity() {
    }

    public static MeshEntity create(UUID id, String name, String description, String environment, long sequence, Instant createdAt) {
        MeshEntity mesh = new MeshEntity();
        mesh.id = id;
        mesh.name = name;
        mesh.description = description;
        mesh.environment = environment;
        mesh.sequence = sequence;
        mesh.createdAt = createdAt;
        return mesh;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getEnvironment() {
        return environment;
    }

    public long getSequence() {
        return sequence;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
