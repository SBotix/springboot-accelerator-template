package com.siabotix.referenceservice.repository;

import com.siabotix.referenceservice.entity.ReferenceType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for {@link ReferenceType}.
 *
 * <p>Use {@code findByCode()} with explicit {@code Optional} handling and throw
 * {@code NotFoundException.forEntity("ReferenceType", code)} when empty.
 * Never use {@code getReferenceById()} — it throws {@code EntityNotFoundException}
 * at proxy access time, which bypasses the {@code GlobalExceptionHandler}.
 */
public interface ReferenceTypeRepository extends JpaRepository<ReferenceType, Long> {

    Optional<ReferenceType> findByCode(String code);

    boolean existsByCode(String code);

    /** Returns all active types ordered for UI display — used by GET /api/v1/reference/types. */
    List<ReferenceType> findAllByActiveTrueOrderByDisplayOrderAscCodeAsc();
}
