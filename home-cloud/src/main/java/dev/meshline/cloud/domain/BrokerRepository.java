package dev.meshline.cloud.domain;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BrokerRepository extends JpaRepository<BrokerEntity, UUID> {
    Optional<BrokerEntity> findByMeshIdAndName(UUID meshId, String name);

    @Query("""
            select b from BrokerEntity b
            where b.actualState <> dev.meshline.cloud.domain.ActualState.ABSENT
              and b.sequence < :cursor
            order by b.sequence desc
            """)
    List<BrokerEntity> pageAll(@Param("cursor") long cursor, Pageable pageable);

    @Query("""
            select b from BrokerEntity b
            where b.meshId = :meshId
              and b.actualState <> dev.meshline.cloud.domain.ActualState.ABSENT
              and b.sequence < :cursor
            order by b.sequence desc
            """)
    List<BrokerEntity> pageByMesh(@Param("meshId") UUID meshId, @Param("cursor") long cursor, Pageable pageable);
}
