package com.siabotix.referenceservice.repository;

import com.siabotix.referenceservice.entity.ReferenceValue;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for {@link ReferenceValue}.
 *
 * <p>All read queries use {@code JOIN FETCH rv.type} to load the parent type eagerly
 * in a single SQL join, avoiding N+1 queries when the service maps entity → DTO
 * and accesses {@code rv.getType().getCode()}.
 *
 * <p>Date-window filter applied to all active-value queries:
 * <ul>
 *   <li>{@code effectiveFrom IS NULL OR effectiveFrom <= CURRENT_DATE} — null means always valid from the past</li>
 *   <li>{@code effectiveTo   IS NULL OR effectiveTo   >= CURRENT_DATE} — null means no expiry</li>
 * </ul>
 *
 * <p>Admin write operations ({@code update}, {@code deactivate}) use
 * {@link #findByType_CodeAndCode} which has no active/date-window filter
 * so inactive or expired values can still be managed.
 */
public interface ReferenceValueRepository extends JpaRepository<ReferenceValue, Long> {

    /**
     * Returns all active, in-window values for a type — used by the primary list endpoint.
     * Results are cached by {@code ReferenceService.getByType()} with key {@code #typeCode}.
     */
    @Query("""
            SELECT rv FROM ReferenceValue rv JOIN FETCH rv.type rt
            WHERE rt.code = :typeCode
              AND rv.active = true AND rt.active = true
              AND (rv.effectiveFrom IS NULL OR rv.effectiveFrom <= CURRENT_DATE)
              AND (rv.effectiveTo   IS NULL OR rv.effectiveTo   >= CURRENT_DATE)
            ORDER BY rv.displayOrder ASC, rv.code ASC
            """)
    List<ReferenceValue> findActiveByTypeCode(@Param("typeCode") String typeCode);

    /**
     * Returns a single active, in-window value — used by the single-code lookup endpoint.
     */
    @Query("""
            SELECT rv FROM ReferenceValue rv JOIN FETCH rv.type rt
            WHERE rt.code = :typeCode AND rv.code = :code
              AND rv.active = true AND rt.active = true
              AND (rv.effectiveFrom IS NULL OR rv.effectiveFrom <= CURRENT_DATE)
              AND (rv.effectiveTo   IS NULL OR rv.effectiveTo   >= CURRENT_DATE)
            """)
    Optional<ReferenceValue> findActiveByTypeCodeAndCode(
            @Param("typeCode") String typeCode,
            @Param("code") String code);

    /**
     * Returns all active, in-window values for a type within a specific external system
     * (e.g. system = "NCPDP"). Used by the {@code /system/{system}/{type}} endpoint.
     */
    @Query("""
            SELECT rv FROM ReferenceValue rv JOIN FETCH rv.type rt
            WHERE rt.code = :typeCode AND rt.externalSystem = :externalSystem
              AND rv.active = true AND rt.active = true
              AND (rv.effectiveFrom IS NULL OR rv.effectiveFrom <= CURRENT_DATE)
              AND (rv.effectiveTo   IS NULL OR rv.effectiveTo   >= CURRENT_DATE)
            ORDER BY rv.displayOrder ASC, rv.code ASC
            """)
    List<ReferenceValue> findActiveByExternalSystemAndTypeCode(
            @Param("externalSystem") String externalSystem,
            @Param("typeCode") String typeCode);

    /**
     * No active/date-window filter — used by update and deactivate operations
     * where the admin must be able to locate any value regardless of status.
     */
    Optional<ReferenceValue> findByType_CodeAndCode(String typeCode, String code);

    /** Duplicate-check before create — scoped to type to allow same code in different types. */
    boolean existsByType_CodeAndCode(String typeCode, String code);

    // ── Bulk read by type codes ───────────────────────────────────────────────
    //
    // All bulk methods use JOIN FETCH rv.type to load the parent type in a single
    // SQL join, preventing N+1 queries when toDto() accesses rv.getType().getCode().
    // Derived query methods cannot express JOIN FETCH, nullable OR date conditions,
    // or CURRENT_DATE — see plan section "Why JPQL @Query instead of derived methods".

    /**
     * Returns active, in-window values for the given type codes.
     * Used by POST /api/v1/reference/bulk/codes?activeOnly=true.
     */
    @Query("""
            SELECT rv FROM ReferenceValue rv JOIN FETCH rv.type rt
            WHERE rt.code IN :typeCodes
              AND rv.active = true AND rt.active = true
              AND (rv.effectiveFrom IS NULL OR rv.effectiveFrom <= CURRENT_DATE)
              AND (rv.effectiveTo   IS NULL OR rv.effectiveTo   >= CURRENT_DATE)
            ORDER BY rt.displayOrder ASC, rv.displayOrder ASC, rv.code ASC
            """)
    List<ReferenceValue> findActiveByTypeCodeIn(@Param("typeCodes") List<String> typeCodes);

    /**
     * Returns all values (including inactive and out-of-window) for the given type codes.
     * Used by POST /api/v1/reference/bulk/codes?activeOnly=false (admin view).
     */
    @Query("""
            SELECT rv FROM ReferenceValue rv JOIN FETCH rv.type rt
            WHERE rt.code IN :typeCodes AND rt.active = true
            ORDER BY rt.displayOrder ASC, rv.displayOrder ASC, rv.code ASC
            """)
    List<ReferenceValue> findAllByTypeCodeIn(@Param("typeCodes") List<String> typeCodes);

    // ── Bulk read by domain ───────────────────────────────────────────────────

    /**
     * Returns active, in-window values for all types belonging to the given domains.
     * Used by POST /api/v1/reference/bulk/domains?activeOnly=true.
     */
    @Query("""
            SELECT rv FROM ReferenceValue rv JOIN FETCH rv.type rt
            WHERE rt.domain IN :domains
              AND rv.active = true AND rt.active = true
              AND (rv.effectiveFrom IS NULL OR rv.effectiveFrom <= CURRENT_DATE)
              AND (rv.effectiveTo   IS NULL OR rv.effectiveTo   >= CURRENT_DATE)
            ORDER BY rt.displayOrder ASC, rv.displayOrder ASC, rv.code ASC
            """)
    List<ReferenceValue> findActiveByDomainIn(@Param("domains") List<String> domains);

    /**
     * Returns all values (including inactive) for types in the given domains.
     * Used by POST /api/v1/reference/bulk/domains?activeOnly=false (admin view).
     */
    @Query("""
            SELECT rv FROM ReferenceValue rv JOIN FETCH rv.type rt
            WHERE rt.domain IN :domains AND rt.active = true
            ORDER BY rt.displayOrder ASC, rv.displayOrder ASC, rv.code ASC
            """)
    List<ReferenceValue> findAllByDomainIn(@Param("domains") List<String> domains);

    // ── Bulk read with explicit date range ────────────────────────────────────
    //
    // Date overlap condition: value's effective window overlaps [from, thru] if
    //   (effectiveFrom IS NULL OR effectiveFrom <= thru) AND
    //   (effectiveTo   IS NULL OR effectiveTo   >= from)
    //
    // The (:activeOnly = false OR rv.active = true) trick implements a conditional
    // active filter in a single JPQL query — avoids duplicating the query for each
    // activeOnly variant. When activeOnly=false the OR short-circuits and all rows pass.

    /**
     * Returns values whose effective window overlaps [from, thru] for the given type codes.
     * Used by POST /api/v1/reference/bulk/codes/date-range.
     */
    @Query("""
            SELECT rv FROM ReferenceValue rv JOIN FETCH rv.type rt
            WHERE rt.code IN :typeCodes AND rt.active = true
              AND (rv.effectiveFrom IS NULL OR rv.effectiveFrom <= :thru)
              AND (rv.effectiveTo   IS NULL OR rv.effectiveTo   >= :from)
              AND (:activeOnly = false OR rv.active = true)
            ORDER BY rt.displayOrder ASC, rv.displayOrder ASC, rv.code ASC
            """)
    List<ReferenceValue> findByTypeCodeInAndDateRange(
            @Param("typeCodes")  List<String> typeCodes,
            @Param("from")       LocalDate    from,
            @Param("thru")       LocalDate    thru,
            @Param("activeOnly") boolean      activeOnly);

    /**
     * Returns values whose effective window overlaps [from, thru] for the given domains.
     * Used by POST /api/v1/reference/bulk/domains/date-range.
     */
    @Query("""
            SELECT rv FROM ReferenceValue rv JOIN FETCH rv.type rt
            WHERE rt.domain IN :domains AND rt.active = true
              AND (rv.effectiveFrom IS NULL OR rv.effectiveFrom <= :thru)
              AND (rv.effectiveTo   IS NULL OR rv.effectiveTo   >= :from)
              AND (:activeOnly = false OR rv.active = true)
            ORDER BY rt.displayOrder ASC, rv.displayOrder ASC, rv.code ASC
            """)
    List<ReferenceValue> findByDomainInAndDateRange(
            @Param("domains")    List<String> domains,
            @Param("from")       LocalDate    from,
            @Param("thru")       LocalDate    thru,
            @Param("activeOnly") boolean      activeOnly);
}
