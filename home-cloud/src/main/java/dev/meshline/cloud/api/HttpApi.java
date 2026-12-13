package dev.meshline.cloud.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.meshline.cloud.service.ControlPlane;
import dev.meshline.cloud.service.IdempotencyService;
import dev.meshline.cloud.service.IncidentService;
import dev.meshline.cloud.service.MessagingService;
import jakarta.validation.Validator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
public class HttpApi {
    private final ControlPlane control;
    private final MessagingService messaging;
    private final IncidentService incidents;
    private final IdempotencyService idempotency;
    private final ObjectMapper mapper;
    private final Validator validator;
    private final boolean agentAuto;

    public HttpApi(
            ControlPlane control,
            MessagingService messaging,
            IncidentService incidents,
            IdempotencyService idempotency,
            ObjectMapper mapper,
            Validator validator,
            @Value("${meshline.agent.auto:true}") boolean agentAuto) {
        this.control = control;
        this.messaging = messaging;
        this.incidents = incidents;
        this.idempotency = idempotency;
        this.mapper = mapper;
        this.validator = validator;
        this.agentAuto = agentAuto;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "up");
    }

    @GetMapping("/ready")
    public Map<String, String> ready() {
        control.listMeshes(1, null);
        return Map.of("status", "ready");
    }

    @GetMapping("/api/v1/runtime")
    public Contracts.RuntimeResponse runtime() {
        return new Contracts.RuntimeResponse("home-cloud", "1.0.0", agentAuto);
    }

    @GetMapping("/api/v1/placement-options")
    public java.util.List<Contracts.PlacementOption> placementOptions() {
        return control.placementOptions();
    }

    @GetMapping("/api/v1/meshes")
    public Contracts.Page<Contracts.MeshResponse> meshes(
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String pageToken) {
        return control.listMeshes(pageSize, pageToken);
    }

    @GetMapping("/api/v1/meshes/{id}")
    public Contracts.MeshResponse mesh(@PathVariable UUID id) {
        return control.getMesh(id);
    }

    @PostMapping("/api/v1/meshes")
    public ResponseEntity<JsonNode> createMesh(
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody String raw) {
        Contracts.CreateMeshRequest request = RequestGuard.parse(mapper, validator, raw, Contracts.CreateMeshRequest.class);
        return idempotency.run(key, "POST", "/api/v1/meshes", raw, () -> control.createMesh(request));
    }

    @GetMapping("/api/v1/brokers")
    public Contracts.Page<Contracts.BrokerResponse> brokers(
            @RequestParam(required = false) UUID meshId,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String pageToken) {
        return control.listBrokers(meshId, pageSize, pageToken);
    }

    @GetMapping("/api/v1/brokers/{id}")
    public ResponseEntity<Contracts.BrokerResponse> broker(@PathVariable UUID id) {
        Contracts.BrokerResponse body = control.getBroker(id);
        return ResponseEntity.ok().eTag("\"" + body.version() + "\"").body(body);
    }

    @PostMapping("/api/v1/brokers")
    public ResponseEntity<JsonNode> createBroker(
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody String raw) {
        Contracts.CreateBrokerRequest request = RequestGuard.parse(mapper, validator, raw, Contracts.CreateBrokerRequest.class);
        return idempotency.run(key, "POST", "/api/v1/brokers", raw, () -> control.createBroker(request));
    }

    @PostMapping("/api/v1/brokers/{id}/drain")
    public ResponseEntity<JsonNode> drain(
            @PathVariable UUID id,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody(required = false) String raw) {
        String body = raw == null ? "" : raw;
        return idempotency.run(key, "POST", "/api/v1/brokers/" + id + "/drain", body, () -> control.drain(id));
    }

    @PostMapping("/api/v1/brokers/{id}/delete")
    public ResponseEntity<JsonNode> delete(
            @PathVariable UUID id,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestBody(required = false) String raw) {
        String body = raw == null ? "" : raw;
        return idempotency.run(key, "POST", "/api/v1/brokers/" + id + "/delete", body, () -> control.delete(id));
    }

    @PostMapping("/api/v1/brokers/{id}/repair")
    public ResponseEntity<JsonNode> repair(
            @PathVariable UUID id,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestHeader(value = "If-Match", required = false) String ifMatch,
            @RequestBody(required = false) String raw) {
        String body = raw == null ? "" : raw;
        return idempotency.run(key, "POST", "/api/v1/brokers/" + id + "/repair", body, () -> control.repair(id, ifMatch));
    }

    @PostMapping("/api/v1/brokers/{id}/queues")
    public Contracts.QueueResponse createQueue(@PathVariable UUID id, @RequestBody String raw) {
        Contracts.CreateQueueRequest request = RequestGuard.parse(mapper, validator, raw, Contracts.CreateQueueRequest.class);
        return control.createQueue(id, request);
    }

    @GetMapping("/api/v1/operations")
    public Contracts.Page<Contracts.OperationResponse> operations(
            @RequestParam(required = false) UUID brokerId,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String pageToken) {
        return control.listOperations(brokerId, pageSize, pageToken);
    }

    @GetMapping("/api/v1/operations/{id}")
    public Contracts.OperationResponse operation(@PathVariable UUID id) {
        return control.getOperation(id);
    }

    @PostMapping("/api/v1/brokers/{id}/messages")
    public Contracts.PublishResponse publish(@PathVariable UUID id, @RequestBody String raw) {
        Contracts.PublishRequest request = RequestGuard.parse(mapper, validator, raw, Contracts.PublishRequest.class);
        return messaging.publish(id, request);
    }

    @PostMapping("/api/v1/brokers/{id}/queues/{queue}/receive")
    public ResponseEntity<Contracts.DeliveryResponse> receive(@PathVariable UUID id, @PathVariable String queue) {
        return messaging.receive(id, queue);
    }

    @PostMapping("/api/v1/brokers/{id}/queues/{queue}/settle")
    public Contracts.SettleResponse settle(@PathVariable UUID id, @PathVariable String queue, @RequestBody String raw) {
        Contracts.SettleRequest request = RequestGuard.parse(mapper, validator, raw, Contracts.SettleRequest.class);
        return messaging.settle(id, queue, request);
    }

    @GetMapping("/api/v1/brokers/{id}/queues/{queue}/dead-letters")
    public java.util.List<Contracts.DeliveryResponse> dead(@PathVariable UUID id, @PathVariable String queue) {
        return messaging.deadLetters(id, queue);
    }

    @PostMapping("/api/v1/brokers/{id}/queues/{queue}/dead-letters/{messageId}/replay")
    public Contracts.ReplayResponse replay(@PathVariable UUID id, @PathVariable String queue, @PathVariable UUID messageId) {
        return messaging.replay(id, queue, messageId);
    }

    @GetMapping("/api/v1/incidents")
    public Contracts.Page<Contracts.IncidentResponse> incidents(
            @RequestParam(defaultValue = "true") boolean open,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String pageToken) {
        return incidents.list(open, pageSize, pageToken);
    }

    @PostMapping("/api/v1/incidents/{id}/acknowledge")
    public Contracts.IncidentResponse acknowledge(
            @PathVariable UUID id,
            @RequestHeader(value = "If-Match", required = false) String ifMatch,
            @RequestBody String raw) {
        Contracts.AcknowledgeRequest request = RequestGuard.parse(mapper, validator, raw, Contracts.AcknowledgeRequest.class);
        return incidents.acknowledge(id, ifMatch, request.note());
    }
}
