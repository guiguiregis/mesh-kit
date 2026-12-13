package dev.meshline.cloud.domain;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IncidentRepository extends JpaRepository<IncidentEntity, UUID> {
    @Query("""
            select i from IncidentEntity i
            where i.brokerId = :brokerId
              and i.queueName = :queueName
              and i.acknowledgedAt is null
            """)
    Optional<IncidentEntity> findOpen(@Param("brokerId") UUID brokerId, @Param("queueName") String queueName);

    @Query("""
            select i from IncidentEntity i
            where i.sequence < :cursor
            order by i.sequence desc
            """)
    List<IncidentEntity> pageAll(@Param("cursor") long cursor, Pageable pageable);

    @Query("""
            select i from IncidentEntity i
            where i.acknowledgedAt is null
              and i.sequence < :cursor
            order by i.sequence desc
            """)
    List<IncidentEntity> pageOpen(@Param("cursor") long cursor, Pageable pageable);

    @Query("""
            select count(i) from IncidentEntity i
            where i.brokerId = :brokerId and i.acknowledgedAt is null
            """)
    long countOpen(@Param("brokerId") UUID brokerId);
}
