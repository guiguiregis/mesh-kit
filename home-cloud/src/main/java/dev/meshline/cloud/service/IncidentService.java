package dev.meshline.cloud.service;

import dev.meshline.cloud.api.ApiException;
import dev.meshline.cloud.api.Contracts;
import dev.meshline.cloud.domain.IncidentEntity;
import dev.meshline.cloud.domain.IncidentRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class IncidentService {
    private final IncidentRepository incidents;
    private final Sequences sequences;

    public IncidentService(IncidentRepository incidents, Sequences sequences) {
        this.incidents = incidents;
        this.sequences = sequences;
    }

    @Transactional
    public IncidentEntity openIfAbsent(UUID brokerId, String queueName, String title, String detail, String impact) {
        return incidents.findOpen(brokerId, queueName).orElseGet(() -> incidents.save(IncidentEntity.open(
                UUID.randomUUID(),
                brokerId,
                queueName,
                title,
                detail,
                impact,
                sequences.next("incident"),
                Instant.now())));
    }

    @Transactional(readOnly = true)
    public long openCount(UUID brokerId) {
        return incidents.countOpen(brokerId);
    }

    @Transactional(readOnly = true)
    public Contracts.Page<Contracts.IncidentResponse> list(boolean openOnly, int pageSize, String pageToken) {
        int size = Pages.size(pageSize);
        long cursor = Pages.cursor(pageToken);
        var fetched = openOnly
                ? incidents.pageOpen(cursor, PageRequest.of(0, size + 1))
                : incidents.pageAll(cursor, PageRequest.of(0, size + 1));
        Contracts.Page<IncidentEntity> sliced = Pages.slice(fetched, size, IncidentEntity::getSequence);
        return new Contracts.Page<>(sliced.items().stream().map(this::view).toList(), sliced.nextPageToken());
    }

    @Transactional
    public Contracts.IncidentResponse acknowledge(UUID id, String ifMatch, String note) {
        IncidentEntity incident = incidents.findById(id).orElseThrow(() -> ApiException.notFound("No incident with that id"));
        ControlPlane.requireMatch(ifMatch, incident.getVersion());
        if (!incident.isOpen()) {
            throw ApiException.state("Incident is already acknowledged");
        }
        incident.acknowledge(note, Instant.now());
        return view(incident);
    }

    private Contracts.IncidentResponse view(IncidentEntity incident) {
        return new Contracts.IncidentResponse(
                incident.getId(),
                incident.getBrokerId(),
                incident.getQueueName(),
                incident.getTitle(),
                incident.getDetail(),
                incident.getImpact(),
                incident.getVersion(),
                incident.getSequence(),
                incident.getOpenedAt(),
                incident.getAcknowledgedAt(),
                incident.getAcknowledgement(),
                incident.isOpen());
    }
}
