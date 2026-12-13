package dev.meshline.cloud.domain;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MeshRepository extends JpaRepository<MeshEntity, UUID> {
    Optional<MeshEntity> findByName(String name);

    @Query("""
            select m from MeshEntity m
            where m.sequence < :cursor
            order by m.sequence desc
            """)
    List<MeshEntity> page(@Param("cursor") long cursor, Pageable pageable);
}
