package dev.meshline.cloud.domain;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface OperationRepository extends JpaRepository<OperationEntity, UUID> {
    List<OperationEntity> findByStatusInOrderByCreatedAtAsc(Collection<OperationStatus> statuses);

    @Query("""
            select o from OperationEntity o
            where o.sequence < :cursor
            order by o.sequence desc
            """)
    List<OperationEntity> pageAll(@Param("cursor") long cursor, Pageable pageable);

    @Query("""
            select o from OperationEntity o
            where o.brokerId = :brokerId
              and o.sequence < :cursor
            order by o.sequence desc
            """)
    List<OperationEntity> pageByBroker(@Param("brokerId") UUID brokerId, @Param("cursor") long cursor, Pageable pageable);
}
