package com.siabotix.referenceservice.repository;

import com.siabotix.referenceservice.entity.ReferenceValue;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * Phase 3 — Spring Data JPA repository for {@link ReferenceValue}.
 *
 * <p>The primary query method {@code findByTypeCodeAndActiveTrue} is used by
 * {@code ReferenceService.getByType()} which is annotated with
 * {@code @Cacheable("referenceValues")} — results are cached after the first DB hit.
 */
public interface ReferenceValueRepository extends JpaRepository<ReferenceValue, Long> {

    // TODO (Phase 3): implement
    List<ReferenceValue> findByTypeCodeAndActiveTrue(String typeCode);

    boolean existsByTypeCodeAndCode(String typeCode, String code);
}
