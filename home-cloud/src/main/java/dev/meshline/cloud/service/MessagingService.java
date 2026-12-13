package dev.meshline.cloud.service;

import dev.meshline.broker.EventBroker;
import dev.meshline.broker.MessageId;
import dev.meshline.broker.PublishResult;
import dev.meshline.broker.SettleOutcome;
import dev.meshline.broker.TopicName;
import dev.meshline.cloud.api.ApiException;
import dev.meshline.cloud.api.Contracts;
import dev.meshline.cloud.domain.ActualState;
import dev.meshline.cloud.domain.BrokerEntity;
import dev.meshline.cloud.runtime.RuntimeRegistry;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class MessagingService {
    private static final Duration LOCK = Duration.ofSeconds(30);
    private final ControlPlane control;
    private final RuntimeRegistry runtimes;
    private final IncidentService incidents;

    public MessagingService(ControlPlane control, RuntimeRegistry runtimes, IncidentService incidents) {
        this.control = control;
        this.runtimes = runtimes;
        this.incidents = incidents;
    }

    @Transactional
    public Contracts.PublishResponse publish(UUID brokerId, Contracts.PublishRequest request) {
        control.requireAccepting(brokerId);
        EventBroker runtime = runtimes.require(brokerId);
        MessageId id = request.messageId() == null || request.messageId().isBlank()
                ? MessageId.random()
                : MessageId.parse(request.messageId());
        PublishResult result = runtime.publish(id, new TopicName(request.topic()), request.payload(), Instant.now());
        return new Contracts.PublishResponse(result.id().value(), result.deliveredTo(), result.duplicate());
    }

    @Transactional
    public ResponseEntity<Contracts.DeliveryResponse> receive(UUID brokerId, String queue) {
        control.requireAccepting(brokerId);
        return runtimes.require(brokerId)
                .receive(queue, Instant.now(), LOCK)
                .map(view -> ResponseEntity.ok(ControlPlane.delivery(view)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @Transactional
    public Contracts.SettleResponse settle(UUID brokerId, String queue, Contracts.SettleRequest request) {
        BrokerEntity broker = control.requireAccepting(brokerId);
        EventBroker runtime = runtimes.require(brokerId);
        SettleOutcome outcome = switch (request.outcome()) {
            case ack -> runtime.ack(queue, request.receipt());
            case nack -> runtime.nack(queue, request.receipt(), Instant.now());
        };
        if (outcome == SettleOutcome.UNKNOWN_RECEIPT) {
            throw ApiException.conflict(
                    "urn:meshline:problem:unknown-receipt",
                    "Unknown receipt",
                    "That receipt is not in flight. It was already settled, or the consumer lock expired.");
        }
        if (outcome == SettleOutcome.DEAD_LETTERED) {
            incidents.openIfAbsent(
                    brokerId,
                    queue,
                    "Guaranteed messages reached the dead-letter queue",
                    "Consumers on " + queue + " failed the message until max deliveries. Last payload was kept on the dead-letter list.",
                    "This queue is not completing work. Other queues on the mesh are unaffected.");
            if (broker.getActualState() == ActualState.RUNNING) {
                broker.setActualState(ActualState.DEGRADED);
                broker.setStatusMessage("A queue is dead-lettering. Guaranteed traffic is still accepted.");
                broker.touch(Instant.now());
            }
        }
        return new Contracts.SettleResponse(outcome.name());
    }

    @Transactional(readOnly = true)
    public List<Contracts.DeliveryResponse> deadLetters(UUID brokerId, String queue) {
        control.requireBroker(brokerId);
        return runtimes.require(brokerId).deadLetters(queue).stream().map(ControlPlane::delivery).toList();
    }

    @Transactional
    public Contracts.ReplayResponse replay(UUID brokerId, String queue, UUID messageId) {
        control.requireAccepting(brokerId);
        EventBroker runtime = runtimes.require(brokerId);
        if (!runtime.replay(queue, messageId)) {
            throw ApiException.notFound("That message is not on the dead-letter list");
        }
        return new Contracts.ReplayResponse(messageId, true);
    }
}
