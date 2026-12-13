package dev.meshline.cloud.seed;

import dev.meshline.cloud.api.Contracts;
import dev.meshline.cloud.domain.BrokerEntity;
import dev.meshline.cloud.domain.MeshEntity;
import dev.meshline.cloud.domain.MeshRepository;
import dev.meshline.cloud.domain.Provider;
import dev.meshline.cloud.service.ControlPlane;
import dev.meshline.cloud.service.MessagingService;
import dev.meshline.cloud.service.Sequences;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

@Component
@ConditionalOnProperty(name = "meshline.seed", havingValue = "true")
public class SampleMesh implements ApplicationRunner {
    private final MeshRepository meshes;
    private final Sequences sequences;
    private final ControlPlane control;
    private final MessagingService messaging;

    public SampleMesh(MeshRepository meshes, Sequences sequences, ControlPlane control, MessagingService messaging) {
        this.meshes = meshes;
        this.sequences = sequences;
        this.control = control;
        this.messaging = messaging;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (meshes.count() > 0) {
            return;
        }
        MeshEntity production = mesh(
                "payments-prod",
                "Card authorization and settlement for Northline Payments. Production traffic from the Ottawa and Montreal regions.",
                "production");
        mesh(
                "payments-staging",
                "Release candidate mesh. Empty until the next cut is placed.",
                "staging");

        BrokerEntity auth = control.installRunning(
                production.getId(),
                "auth-ca-central",
                Provider.aws,
                "ca-central-1",
                "business",
                "Broker is accepting guaranteed traffic.");
        control.createQueue(auth.getId(), new Contracts.CreateQueueRequest("auth.decision", 5, "payments/cards/>"));
        messaging.publish(auth.getId(), new Contracts.PublishRequest(
                "payments/cards/auth",
                "{\"authorizationId\":\"auth_7f3a\",\"result\":\"approved\",\"amountCents\":1820,\"currency\":\"CAD\"}",
                null));
        messaging.publish(auth.getId(), new Contracts.PublishRequest(
                "payments/cards/auth",
                "{\"authorizationId\":\"auth_91c2\",\"result\":\"declined\",\"amountCents\":6400,\"currency\":\"CAD\"}",
                null));

        BrokerEntity settlement = control.installRunning(
                production.getId(),
                "settle-gcp",
                Provider.gcp,
                "northamerica-northeast1",
                "business",
                "Broker is accepting guaranteed traffic.");
        control.createQueue(settlement.getId(), new Contracts.CreateQueueRequest("settlement.inbound", 3, "payments/settlement/>"));
        failUntilDead(settlement.getId(), "{\"instructionId\":\"set_2201\",\"merchant\":\"northline-merchant\",\"amountCents\":1820,\"currency\":\"CAD\"}");
        failUntilDead(settlement.getId(), "{\"instructionId\":\"set_2202\",\"merchant\":\"northline-merchant\",\"amountCents\":6400,\"currency\":\"CAD\"}");

        control.installProvisioning(production.getId(), "ledger-k8s", Provider.kubernetes, "ottawa-eks");
    }

    private void failUntilDead(UUID brokerId, String payload) {
        messaging.publish(brokerId, new Contracts.PublishRequest("payments/settlement/post", payload, null));
        for (int attempt = 0; attempt < 3; attempt++) {
            var delivery = messaging.receive(brokerId, "settlement.inbound");
            if (delivery.getBody() == null) {
                throw new IllegalStateException("expected a settlement message");
            }
            messaging.settle(brokerId, "settlement.inbound", new Contracts.SettleRequest(
                    delivery.getBody().receipt(),
                    Contracts.SettleRequest.Outcome.nack));
        }
    }

    private MeshEntity mesh(String name, String description, String environment) {
        return meshes.save(MeshEntity.create(UUID.randomUUID(), name, description, environment, sequences.next("mesh"), Instant.now()));
    }
}
