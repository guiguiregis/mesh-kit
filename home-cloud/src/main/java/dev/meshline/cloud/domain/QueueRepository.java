package dev.meshline.cloud.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QueueRepository extends JpaRepository<QueueEntity, UUID> {
    List<QueueEntity> findByBrokerIdOrderByNameAsc(UUID brokerId);

    Optional<QueueEntity> findByBrokerIdAndName(UUID brokerId, String name);
}
