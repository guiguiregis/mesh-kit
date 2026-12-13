package dev.meshline.cloud.api;

import dev.meshline.cloud.domain.Provider;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class Contracts {
    private Contracts() {
    }

    public record Page<T>(List<T> items, String nextPageToken) {
    }

    public record MeshResponse(UUID id, String name, String description, String environment, long sequence, Instant createdAt) {
    }

    public record CreateMeshRequest(
            @NotBlank @Pattern(regexp = "[a-z][a-z0-9-]{2,40}") String name,
            @NotBlank @Size(max = 400) String description,
            @NotBlank @Pattern(regexp = "production|staging|development") String environment
    ) {
    }

    public record QueueResponse(
            String name,
            String filter,
            int maxDeliveries,
            int pending,
            int inflight,
            int dead
    ) {
    }

    public record BrokerResponse(
            UUID id,
            UUID meshId,
            String name,
            String provider,
            String region,
            String plan,
            String desiredState,
            String actualState,
            String statusMessage,
            String placementResourceId,
            String placementManifest,
            long version,
            long sequence,
            Instant createdAt,
            Instant updatedAt,
            List<QueueResponse> queues
    ) {
    }

    public record CreateBrokerRequest(
            @NotNull UUID meshId,
            @NotBlank @Pattern(regexp = "[a-z][a-z0-9-]{2,40}") String name,
            @NotNull Provider provider,
            @NotBlank String region,
            @NotBlank @Pattern(regexp = "developer|business") String plan
    ) {
    }

    public record CreateQueueRequest(
            @NotBlank @Pattern(regexp = "[a-z][a-z0-9._-]{1,62}") String name,
            @Min(1) @Max(20) int maxDeliveries,
            @NotBlank @Size(max = 255) String filter
    ) {
    }

    public record OperationResponse(
            UUID id,
            UUID brokerId,
            String kind,
            String status,
            String phase,
            int progress,
            String error,
            long sequence,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record PublishRequest(
            @NotBlank @Size(max = 255) String topic,
            @NotNull @Size(max = 32768) String payload,
            @Size(max = 64) String messageId
    ) {
    }

    public record PublishResponse(UUID messageId, int deliveredTo, boolean duplicate) {
    }

    public record DeliveryResponse(
            UUID messageId,
            String topic,
            String payload,
            int deliveryCount,
            String receipt,
            String queue,
            String deadReason
    ) {
    }

    public record SettleRequest(@NotBlank String receipt, @NotNull Outcome outcome) {
        public enum Outcome { ack, nack }
    }

    public record SettleResponse(String outcome) {
    }

    public record ReplayResponse(UUID messageId, boolean replayed) {
    }

    public record IncidentResponse(
            UUID id,
            UUID brokerId,
            String queueName,
            String title,
            String detail,
            String impact,
            long version,
            long sequence,
            Instant openedAt,
            Instant acknowledgedAt,
            String acknowledgement,
            boolean open
    ) {
    }

    public record AcknowledgeRequest(@NotBlank @Size(max = 500) String note) {
    }

    public record PlacementOption(String provider, List<String> regions) {
    }

    public record RuntimeResponse(String service, String version, boolean agentAuto) {
    }
}
