package com.siabotix.referenceservice.repository;

import com.siabotix.referenceservice.entity.ReferenceType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * Phase 3 — Spring Data JPA repository for {@link ReferenceType}.
 *
 * <p>Use {@code findByCode()} with explicit {@code Optional} handling and throw
 * {@code NotFoundException.forEntity("ReferenceType", code)} when empty.
 * Never use {@code getById()} — it throws {@code EntityNotFoundException} at proxy
 * access time, which is harder to control.
 */
public interface ReferenceTypeRepository extends JpaRepository<ReferenceType, Long> {

    // TODO (Phase 3): implement
    Optional<ReferenceType> findByCode(String code);

    boolean existsByCode(String code);
}
