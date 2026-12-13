package dev.meshline.cloud.domain;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SequenceRepository extends JpaRepository<SequenceRow, String> {
}
