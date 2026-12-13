package dev.meshline.cloud.agent;

import dev.meshline.cloud.domain.ActualState;
import dev.meshline.cloud.domain.BrokerEntity;
import dev.meshline.cloud.domain.BrokerRepository;
import dev.meshline.cloud.domain.OperationEntity;
import dev.meshline.cloud.domain.OperationKind;
import dev.meshline.cloud.domain.OperationRepository;
import dev.meshline.cloud.domain.OperationStatus;
import dev.meshline.cloud.runtime.RuntimeRegistry;
import dev.meshline.cloud.service.IncidentService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class CloudAgent {
    private final OperationRepository operations;
    private final BrokerRepository brokers;
    private final RuntimeRegistry runtimes;
    private final IncidentService incidents;

    public CloudAgent(
            OperationRepository operations,
            BrokerRepository brokers,
            RuntimeRegistry runtimes,
            IncidentService incidents) {
        this.operations = operations;
        this.brokers = brokers;
        this.runtimes = runtimes;
        this.incidents = incidents;
    }

    @Transactional
    public int tick() {
        List<OperationEntity> active = operations.findByStatusInOrderByCreatedAtAsc(
                List.of(OperationStatus.ACCEPTED, OperationStatus.RUNNING));
        Instant now = Instant.now();
        for (OperationEntity operation : active) {
            advance(operation, now);
        }
        return active.size();
    }

    private void advance(OperationEntity operation, Instant now) {
        BrokerEntity broker = brokers.findById(operation.getBrokerId()).orElse(null);
        if (broker == null) {
            operation.setStatus(OperationStatus.FAILED);
            operation.setError("Broker no longer exists");
            operation.touch(now);
            return;
        }
        try {
            switch (operation.getPhase()) {
                case "accepted" -> {
                    operation.setStatus(OperationStatus.RUNNING);
                    operation.setPhase("allocating");
                    operation.setProgress(35);
                    broker.setStatusMessage(statusFor(operation, "Allocating a place on " + broker.getProvider() + " / " + broker.getRegion()));
                }
                case "allocating" -> {
                    if (operation.getKind() == OperationKind.PROVISION) {
                        broker.setPlacementResourceId(broker.getProvider() + ":" + broker.getRegion() + ":" + broker.getName());
                        broker.setPlacementManifest(Regions.manifest(broker));
                    }
                    operation.setPhase("configuring");
                    operation.setProgress(70);
                    broker.setStatusMessage(statusFor(operation, "Configuring the broker runtime"));
                }
                case "configuring" -> finish(operation, broker);
                default -> throw new IllegalStateException("unknown phase " + operation.getPhase());
            }
            operation.touch(now);
            broker.touch(now);
        } catch (RuntimeException ex) {
            operation.setStatus(OperationStatus.FAILED);
            operation.setProgress(100);
            operation.setError(ex.getMessage());
            operation.touch(now);
            broker.setActualState(ActualState.FAILED);
            broker.setStatusMessage(ex.getMessage());
            broker.touch(now);
            incidents.openIfAbsent(
                    broker.getId(),
                    "broker",
                    "Cloud agent could not finish " + operation.getKind(),
                    ex.getMessage() == null ? "The agent failed without a message" : ex.getMessage(),
                    "The broker is not ready. Traffic is not being accepted.");
        }
    }

    private void finish(OperationEntity operation, BrokerEntity broker) {
        switch (operation.getKind()) {
            case PROVISION -> {
                runtimes.attach(broker.getId());
                broker.setActualState(ActualState.RUNNING);
                broker.setStatusMessage("Broker is accepting guaranteed traffic.");
            }
            case DRAIN -> {
                broker.setActualState(ActualState.DRAINED);
                broker.setStatusMessage("Drained. Publishes are rejected. Queues are kept for inspection.");
            }
            case DELETE -> {
                runtimes.discard(broker.getId());
                broker.setActualState(ActualState.ABSENT);
                broker.setStatusMessage("Deleted.");
            }
            case REPAIR -> {
                broker.setActualState(ActualState.RUNNING);
                broker.setStatusMessage("Repaired. Dead letters were kept for replay.");
            }
        }
        operation.setStatus(OperationStatus.SUCCEEDED);
        operation.setPhase("ready");
        operation.setProgress(100);
    }

    private static String statusFor(OperationEntity operation, String provisionMessage) {
        return switch (operation.getKind()) {
            case PROVISION -> provisionMessage;
            case DRAIN -> "Draining";
            case DELETE -> "Deleting";
            case REPAIR -> "Repairing";
        };
    }
}

@Component
@ConditionalOnProperty(name = "meshline.agent.auto", havingValue = "true", matchIfMissing = true)
class AgentScheduler {
    private final CloudAgent agent;

    AgentScheduler(CloudAgent agent) {
        this.agent = agent;
    }

    @Scheduled(fixedDelayString = "${meshline.agent.delay-ms:800}")
    void tick() {
        agent.tick();
    }
}
