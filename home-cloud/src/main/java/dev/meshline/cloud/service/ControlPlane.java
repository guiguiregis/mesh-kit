package dev.meshline.cloud.service;

import dev.meshline.broker.DeliveryView;
import dev.meshline.broker.EventBroker;
import dev.meshline.broker.QueueName;
import dev.meshline.broker.QueueStats;
import dev.meshline.broker.TopicFilter;
import dev.meshline.cloud.api.ApiException;
import dev.meshline.cloud.api.Contracts;
import dev.meshline.cloud.domain.ActualState;
import dev.meshline.cloud.domain.BrokerEntity;
import dev.meshline.cloud.domain.BrokerRepository;
import dev.meshline.cloud.domain.DesiredState;
import dev.meshline.cloud.domain.MeshEntity;
import dev.meshline.cloud.domain.MeshRepository;
import dev.meshline.cloud.domain.OperationEntity;
import dev.meshline.cloud.domain.OperationKind;
import dev.meshline.cloud.domain.OperationRepository;
import dev.meshline.cloud.domain.OperationStatus;
import dev.meshline.cloud.domain.Provider;
import dev.meshline.cloud.domain.QueueEntity;
import dev.meshline.cloud.domain.QueueRepository;
import dev.meshline.cloud.agent.Regions;
import dev.meshline.cloud.runtime.RuntimeRegistry;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class ControlPlane {
    private final MeshRepository meshes;
    private final BrokerRepository brokers;
    private final QueueRepository queues;
    private final OperationRepository operations;
    private final Sequences sequences;
    private final RuntimeRegistry runtimes;
    private final IncidentService incidents;

    public ControlPlane(
            MeshRepository meshes,
            BrokerRepository brokers,
            QueueRepository queues,
            OperationRepository operations,
            Sequences sequences,
            RuntimeRegistry runtimes,
            IncidentService incidents) {
        this.meshes = meshes;
        this.brokers = brokers;
        this.queues = queues;
        this.operations = operations;
        this.sequences = sequences;
        this.runtimes = runtimes;
        this.incidents = incidents;
    }

    @Transactional
    public ResponseEntity<Contracts.MeshResponse> createMesh(Contracts.CreateMeshRequest request) {
        if (meshes.findByName(request.name()).isPresent()) {
            throw ApiException.conflict("urn:meshline:problem:conflict", "Name in use", "A mesh named " + request.name() + " already exists");
        }
        Instant now = Instant.now();
        MeshEntity mesh = meshes.save(MeshEntity.create(
                UUID.randomUUID(),
                request.name(),
                request.description(),
                request.environment(),
                sequences.next("mesh"),
                now));
        return ResponseEntity.created(URI.create("/api/v1/meshes/" + mesh.getId())).body(mesh(mesh));
    }

    @Transactional(readOnly = true)
    public Contracts.Page<Contracts.MeshResponse> listMeshes(int pageSize, String pageToken) {
        int size = Pages.size(pageSize);
        List<MeshEntity> fetched = meshes.page(Pages.cursor(pageToken), PageRequest.of(0, size + 1));
        Contracts.Page<MeshEntity> sliced = Pages.slice(fetched, size, MeshEntity::getSequence);
        return new Contracts.Page<>(sliced.items().stream().map(this::mesh).toList(), sliced.nextPageToken());
    }

    @Transactional(readOnly = true)
    public Contracts.MeshResponse getMesh(UUID id) {
        return mesh(requireMesh(id));
    }

    @Transactional
    public ResponseEntity<Contracts.OperationResponse> createBroker(Contracts.CreateBrokerRequest request) {
        requireMesh(request.meshId());
        if (!Regions.allowed(request.provider(), request.region())) {
            throw ApiException.validation("region " + request.region() + " is not enabled for " + request.provider()
                    + ". Enabled: " + Regions.of(request.provider()));
        }
        if (brokers.findByMeshIdAndName(request.meshId(), request.name()).isPresent()) {
            throw ApiException.conflict("urn:meshline:problem:conflict", "Name in use", "That broker name is already used on this mesh");
        }
        Instant now = Instant.now();
        BrokerEntity broker = brokers.save(BrokerEntity.create(
                UUID.randomUUID(),
                request.meshId(),
                request.name(),
                request.provider(),
                request.region(),
                request.plan(),
                DesiredState.RUNNING,
                ActualState.PROVISIONING,
                sequences.next("broker"),
                now));
        broker.setStatusMessage("Accepted. The cloud agent has not placed this broker yet.");
        OperationEntity operation = accept(broker.getId(), OperationKind.PROVISION, now);
        return accepted(operation);
    }

    @Transactional(readOnly = true)
    public Contracts.Page<Contracts.BrokerResponse> listBrokers(UUID meshId, int pageSize, String pageToken) {
        int size = Pages.size(pageSize);
        long cursor = Pages.cursor(pageToken);
        List<BrokerEntity> fetched = meshId == null
                ? brokers.pageAll(cursor, PageRequest.of(0, size + 1))
                : brokers.pageByMesh(meshId, cursor, PageRequest.of(0, size + 1));
        Contracts.Page<BrokerEntity> sliced = Pages.slice(fetched, size, BrokerEntity::getSequence);
        return new Contracts.Page<>(sliced.items().stream().map(this::broker).toList(), sliced.nextPageToken());
    }

    @Transactional(readOnly = true)
    public Contracts.BrokerResponse getBroker(UUID id) {
        return broker(requireBroker(id));
    }

    @Transactional
    public ResponseEntity<Contracts.OperationResponse> drain(UUID id) {
        BrokerEntity broker = requireBroker(id);
        if (broker.getActualState() != ActualState.RUNNING && broker.getActualState() != ActualState.DEGRADED) {
            throw ApiException.state("Only a running or degraded broker can be drained");
        }
        ensureIdle(id);
        Instant now = Instant.now();
        broker.setDesiredState(DesiredState.DRAINED);
        broker.setActualState(ActualState.DRAINING);
        broker.setStatusMessage("Draining. Publishes will be rejected once the operation finishes.");
        broker.touch(now);
        return accepted(accept(id, OperationKind.DRAIN, now));
    }

    @Transactional
    public ResponseEntity<Contracts.OperationResponse> delete(UUID id) {
        BrokerEntity broker = requireBroker(id);
        if (broker.getActualState() != ActualState.DRAINED && broker.getActualState() != ActualState.FAILED) {
            throw ApiException.state("Drain the broker before deleting it");
        }
        ensureIdle(id);
        Instant now = Instant.now();
        broker.setDesiredState(DesiredState.ABSENT);
        broker.setActualState(ActualState.DELETING);
        broker.setStatusMessage("Deleting.");
        broker.touch(now);
        return accepted(accept(id, OperationKind.DELETE, now));
    }

    @Transactional
    public ResponseEntity<Contracts.OperationResponse> repair(UUID id, String ifMatch) {
        BrokerEntity broker = requireBroker(id);
        requireMatch(ifMatch, broker.getVersion());
        if (broker.getActualState() != ActualState.DEGRADED) {
            throw ApiException.state("Only a degraded broker can be repaired");
        }
        if (incidents.openCount(id) > 0) {
            throw ApiException.state("Acknowledge the open incident before repairing the broker");
        }
        ensureIdle(id);
        Instant now = Instant.now();
        broker.setStatusMessage("Repair accepted. Dead letters stay available for replay.");
        broker.touch(now);
        return accepted(accept(id, OperationKind.REPAIR, now));
    }

    @Transactional
    public Contracts.QueueResponse createQueue(UUID brokerId, Contracts.CreateQueueRequest request) {
        BrokerEntity broker = requireAccepting(brokerId);
        if (queues.findByBrokerIdAndName(brokerId, request.name()).isPresent()) {
            throw ApiException.conflict("urn:meshline:problem:conflict", "Name in use", "That queue already exists on this broker");
        }
        QueueName name = new QueueName(request.name());
        TopicFilter filter = new TopicFilter(request.filter());
        QueueEntity saved = queues.save(QueueEntity.create(UUID.randomUUID(), brokerId, name.value(), request.maxDeliveries(), filter.value()));
        EventBroker runtime = runtimes.require(brokerId);
        runtime.addQueue(name, request.maxDeliveries());
        runtime.subscribe(name, filter);
        return queue(saved, runtime);
    }

    @Transactional(readOnly = true)
    public Contracts.Page<Contracts.OperationResponse> listOperations(UUID brokerId, int pageSize, String pageToken) {
        int size = Pages.size(pageSize);
        long cursor = Pages.cursor(pageToken);
        List<OperationEntity> fetched = brokerId == null
                ? operations.pageAll(cursor, PageRequest.of(0, size + 1))
                : operations.pageByBroker(brokerId, cursor, PageRequest.of(0, size + 1));
        Contracts.Page<OperationEntity> sliced = Pages.slice(fetched, size, OperationEntity::getSequence);
        return new Contracts.Page<>(sliced.items().stream().map(this::operation).toList(), sliced.nextPageToken());
    }

    @Transactional(readOnly = true)
    public Contracts.OperationResponse getOperation(UUID id) {
        return operation(operations.findById(id).orElseThrow(() -> ApiException.notFound("No operation with that id")));
    }

    @Transactional(readOnly = true)
    public List<Contracts.PlacementOption> placementOptions() {
        List<Contracts.PlacementOption> options = new ArrayList<>();
        for (Provider provider : Provider.values()) {
            options.add(new Contracts.PlacementOption(provider.name(), Regions.of(provider)));
        }
        return options;
    }

    /** Installed as already running, for the sample mesh. The public API always goes through an operation. */
    @Transactional
    public BrokerEntity installRunning(UUID meshId, String name, Provider provider, String region, String plan, String status) {
        Instant now = Instant.now();
        BrokerEntity broker = brokers.save(BrokerEntity.create(
                UUID.randomUUID(),
                meshId,
                name,
                provider,
                region,
                plan,
                DesiredState.RUNNING,
                ActualState.RUNNING,
                sequences.next("broker"),
                now));
        broker.setPlacementResourceId(provider + ":" + region + ":" + name);
        broker.setPlacementManifest(Regions.manifest(broker));
        broker.setStatusMessage(status);
        runtimes.attach(broker.getId());
        return broker;
    }

    @Transactional
    public BrokerEntity installProvisioning(UUID meshId, String name, Provider provider, String region) {
        Instant now = Instant.now();
        BrokerEntity broker = brokers.save(BrokerEntity.create(
                UUID.randomUUID(),
                meshId,
                name,
                provider,
                region,
                "business",
                DesiredState.RUNNING,
                ActualState.PROVISIONING,
                sequences.next("broker"),
                now));
        broker.setStatusMessage("Accepted. The cloud agent has not placed this broker yet.");
        accept(broker.getId(), OperationKind.PROVISION, now);
        return broker;
    }

    public BrokerEntity requireBroker(UUID id) {
        return brokers.findById(id).orElseThrow(() -> ApiException.notFound("No broker with that id"));
    }

    public BrokerEntity requireAccepting(UUID id) {
        BrokerEntity broker = requireBroker(id);
        if (broker.getActualState() != ActualState.RUNNING && broker.getActualState() != ActualState.DEGRADED) {
            throw ApiException.state("Broker is " + broker.getActualState() + " and is not accepting traffic");
        }
        return broker;
    }

    private MeshEntity requireMesh(UUID id) {
        return meshes.findById(id).orElseThrow(() -> ApiException.notFound("No mesh with that id"));
    }

    private void ensureIdle(UUID brokerId) {
        boolean busy = operations.findByStatusInOrderByCreatedAtAsc(List.of(OperationStatus.ACCEPTED, OperationStatus.RUNNING))
                .stream()
                .anyMatch(operation -> operation.getBrokerId().equals(brokerId));
        if (busy) {
            throw ApiException.state("A long-running operation is already in progress for this broker");
        }
    }

    private OperationEntity accept(UUID brokerId, OperationKind kind, Instant now) {
        return operations.save(OperationEntity.accept(UUID.randomUUID(), brokerId, kind, sequences.next("operation"), now));
    }

    private ResponseEntity<Contracts.OperationResponse> accepted(OperationEntity operation) {
        return ResponseEntity.accepted()
                .location(URI.create("/api/v1/operations/" + operation.getId()))
                .body(operation(operation));
    }

    private Contracts.MeshResponse mesh(MeshEntity mesh) {
        return new Contracts.MeshResponse(mesh.getId(), mesh.getName(), mesh.getDescription(), mesh.getEnvironment(), mesh.getSequence(), mesh.getCreatedAt());
    }

    public Contracts.BrokerResponse broker(BrokerEntity entity) {
        EventBroker runtime = runtimes.find(entity.getId()).orElse(null);
        List<Contracts.QueueResponse> queueResponses = queues.findByBrokerIdOrderByNameAsc(entity.getId()).stream()
                .map(queue -> queue(queue, runtime))
                .toList();
        return new Contracts.BrokerResponse(
                entity.getId(),
                entity.getMeshId(),
                entity.getName(),
                entity.getProvider().name(),
                entity.getRegion(),
                entity.getPlan(),
                entity.getDesiredState().name(),
                entity.getActualState().name(),
                entity.getStatusMessage(),
                entity.getPlacementResourceId(),
                entity.getPlacementManifest(),
                entity.getVersion(),
                entity.getSequence(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                queueResponses);
    }

    private Contracts.QueueResponse queue(QueueEntity entity, EventBroker runtime) {
        int pending = 0;
        int inflight = 0;
        int dead = 0;
        if (runtime != null && runtime.hasQueue(entity.getName())) {
            for (QueueStats stats : runtime.stats()) {
                if (stats.name().equals(entity.getName())) {
                    pending = stats.pending();
                    inflight = stats.inflight();
                    dead = stats.dead();
                }
            }
        }
        return new Contracts.QueueResponse(entity.getName(), entity.getFilter(), entity.getMaxDeliveries(), pending, inflight, dead);
    }

    public Contracts.OperationResponse operation(OperationEntity entity) {
        return new Contracts.OperationResponse(
                entity.getId(),
                entity.getBrokerId(),
                entity.getKind().name(),
                entity.getStatus().name(),
                entity.getPhase(),
                entity.getProgress(),
                entity.getError(),
                entity.getSequence(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }

    public static void requireMatch(String ifMatch, long version) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw ApiException.precondition("If-Match is required");
        }
        String token = ifMatch.trim();
        String weak = "W/\"" + version + "\"";
        String strong = "\"" + version + "\"";
        if (!token.equals(weak) && !token.equals(strong)) {
            throw ApiException.precondition("The resource changed. Refresh it and retry.");
        }
    }

    public static Contracts.DeliveryResponse delivery(DeliveryView view) {
        return new Contracts.DeliveryResponse(
                view.messageId(),
                view.topic(),
                view.payload(),
                view.deliveryCount(),
                view.receipt(),
                view.queue(),
                view.deadReason());
    }
}
