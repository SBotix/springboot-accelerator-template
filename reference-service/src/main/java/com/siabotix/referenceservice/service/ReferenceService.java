package com.siabotix.referenceservice.service;

import com.siabotix.referenceservice.dto.CreateReferenceRequest;
import com.siabotix.referenceservice.dto.CreateReferenceTypeRequest;
import com.siabotix.referenceservice.dto.ReferenceTypeDto;
import com.siabotix.referenceservice.dto.ReferenceValueDto;
import com.siabotix.referenceservice.dto.UpdateReferenceRequest;
import com.siabotix.referenceservice.dto.UpdateReferenceTypeRequest;
import com.siabotix.referenceservice.entity.ReferenceType;
import com.siabotix.referenceservice.entity.ReferenceValue;
import com.siabotix.referenceservice.exception.BusinessException;
import com.siabotix.referenceservice.exception.ErrorCode;
import com.siabotix.referenceservice.exception.NotFoundException;
import com.siabotix.referenceservice.repository.ReferenceTypeRepository;
import com.siabotix.referenceservice.repository.ReferenceValueRepository;
import com.siabotix.referenceservice.security.IamAuthorizationFilter;
import com.siabotix.referenceservice.security.iam.IamAuthorizationResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Business logic for reference data management.
 *
 * <p>Transaction strategy: class-level {@code readOnly = true} optimises read queries
 * (no dirty-checking, read-only Hibernate flush mode). Write methods override with
 * {@code @Transactional} (default read-write).
 *
 * <p>Caching strategy (Caffeine, 10-minute TTL, max 500 entries):
 * <ul>
 *   <li>{@code referenceTypes}   — keyed by SimpleKey.EMPTY (no-arg listTypes)</li>
 *   <li>{@code referenceValues}  — keyed by typeCode or "system:typeCode"</li>
 *   <li>{@code referenceValue}   — keyed by "typeCode:code"</li>
 * </ul>
 * Write methods evict all entries from all three caches for simplicity.
 * Cache keys always use normalised UPPER_SNAKE_CASE (enforced by @Pattern in DTOs).
 *
 * <p>OWASP controls:
 * <ul>
 *   <li>A01 Mass Assignment: explicit field-by-field mapping; no BeanUtils.copyProperties.</li>
 *   <li>A03 Injection: all DB access via JPQL parameterised queries; no string concatenation.</li>
 *   <li>A03 Input Size: metadata key count capped at 50 before insert/update.</li>
 *   <li>A09 Audit Logging: INFO-level log for every write with typeCode + code.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReferenceService {

    private static final Logger log = LoggerFactory.getLogger(ReferenceService.class);
    private static final int METADATA_MAX_KEYS = 50;

    private final ReferenceTypeRepository referenceTypeRepository;
    private final ReferenceValueRepository referenceValueRepository;

    // ── Read operations ───────────────────────────────────────────────────────

    /**
     * Returns all active reference types ordered by displayOrder, then code.
     */
    @Cacheable("referenceTypes")
    public List<ReferenceTypeDto> listTypes() {
        log.debug("listTypes cache miss — loading from DB");
        return referenceTypeRepository.findAllByActiveTrueOrderByDisplayOrderAscCodeAsc()
                .stream() // convert List<ReferenceType> to Stream<ReferenceType>
                .map(this::toTypeDto) // map each ReferenceType to ReferenceTypeDto
                .toList(); // collect results into List<ReferenceTypeDto>
    }

    /**
     * Returns all active, in-window reference values for the given type code.
     *
     * @param typeCode the reference type (e.g. COUNTRY) — must exist and be active
     * @throws NotFoundException if the type code does not exist in the database
     */
    // TODO: need to get values (active only and with date window) by typecode
    
    @Cacheable(value = "referenceValues", key = "#typeCode")
    public List<ReferenceValueDto> getByType(String typeCode) {
        log.debug("getByType cache miss typeCode={} — loading from DB", typeCode);

        if (!referenceTypeRepository.existsByCode(typeCode)) {
            throw NotFoundException.forEntity("ReferenceType", typeCode);
        }
        return referenceValueRepository.findActiveByTypeCode(typeCode)
                .stream()
                .map(this::toDto)
                .toList();
    }

    /**
     * Returns a single active, in-window reference value by type and code.
     *
     * @throws NotFoundException if the value does not exist or is outside its date window
     */
    @Cacheable(value = "referenceValue", key = "#typeCode + ':' + #code")
    public ReferenceValueDto getByTypeAndCode(String typeCode, String code) {
        log.debug("getByTypeAndCode cache miss typeCode={} code={} — loading from DB", typeCode, code);

        return referenceValueRepository.findActiveByTypeCodeAndCode(typeCode, code)
                .map(this::toDto)
                .orElseThrow(() -> NotFoundException.forEntity(
                        "ReferenceValue", typeCode + "/" + code));
    }

    /**
     * Returns all active, in-window values for a type within a specific external system
     * (e.g. NCPDP). The type must belong to the given external system.
     *
     * @param externalSystem the external standard identifier (e.g. "NCPDP")
     * @param typeCode       the type code within that system (e.g. "NCPDP_TRANSACTION_TYPE")
     * @throws NotFoundException if no active type matches the system + typeCode combination
     */
    @Cacheable(value = "referenceValues", key = "#externalSystem + ':' + #typeCode")
    public List<ReferenceValueDto> getBySystem(String externalSystem, String typeCode) {
        log.debug("getBySystem cache miss system={} typeCode={} — loading from DB",
                externalSystem, typeCode);

        List<ReferenceValueDto> results = referenceValueRepository
                .findActiveByExternalSystemAndTypeCode(externalSystem, typeCode)
                .stream()
                .map(this::toDto)
                .toList();

        if (results.isEmpty() && !referenceTypeRepository.existsByCode(typeCode)) {
            throw NotFoundException.forEntity("ReferenceType", externalSystem + "/" + typeCode);
        }
        return results;
    }

    // ── Write operations ──────────────────────────────────────────────────────

    /**
     * Creates a new reference value under an existing type.
     *
     * @throws NotFoundException    if the type code does not exist
     * @throws BusinessException    if a value with the same code already exists under the type
     */
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "referenceValues", allEntries = true),
            @CacheEvict(value = "referenceValue",  allEntries = true)
    })
    public ReferenceValueDto create(CreateReferenceRequest request) {
        ReferenceType type = referenceTypeRepository.findByCode(request.getTypeCode())
                .orElseThrow(() -> NotFoundException.forEntity("ReferenceType", request.getTypeCode()));

        if (referenceValueRepository.existsByType_CodeAndCode(request.getTypeCode(), request.getCode())) {
            throw new BusinessException(ErrorCode.DUPLICATE_RESOURCE,
                    "Reference value '" + request.getCode()
                            + "' already exists for type '" + request.getTypeCode() + "'");
        }

        validateMetadataSize(request.getMetadata() != null ? request.getMetadata().size() : 0);

        ReferenceValue entity = new ReferenceValue();
        entity.setType(type);
        entity.setCode(request.getCode());
        entity.setName(request.getName());
        entity.setDescription(request.getDescription());
        entity.setTooltip(request.getTooltip());
        entity.setCategory(request.getCategory());
        entity.setMetadata(request.getMetadata());
        entity.setDisplayOrder(request.getDisplayOrder() != null ? request.getDisplayOrder() : 0);
        entity.setCreatedBy(getCurrentUsername());

        ReferenceValue saved = referenceValueRepository.save(entity);
        log.info("CREATE reference value typeCode={} code={}", request.getTypeCode(), request.getCode());
        return toDto(saved);
    }

    /**
     * Updates mutable fields of an existing reference value.
     * Only non-null fields in the request are applied (partial update).
     *
     * @param typeCode the type the value belongs to
     * @param code     the value's code
     * @throws NotFoundException if no value exists with that typeCode + code
     */
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "referenceValues", allEntries = true),
            @CacheEvict(value = "referenceValue",  allEntries = true),
            @CacheEvict(value = "referenceTypes",  allEntries = true)
    })
    public ReferenceValueDto update(String typeCode, String code, UpdateReferenceRequest request) {
        ReferenceValue entity = referenceValueRepository.findByType_CodeAndCode(typeCode, code)
                .orElseThrow(() -> NotFoundException.forEntity("ReferenceValue", typeCode + "/" + code));

        if (request.getMetadata() != null) {
            validateMetadataSize(request.getMetadata().size());
        }

        // Explicit field-by-field mapping — OWASP A01: no mass assignment
        if (request.getName()        != null) entity.setName(request.getName());
        if (request.getDescription() != null) entity.setDescription(request.getDescription());
        if (request.getTooltip()     != null) entity.setTooltip(request.getTooltip());
        if (request.getCategory()    != null) entity.setCategory(request.getCategory());
        if (request.getDisplayOrder()!= null) entity.setDisplayOrder(request.getDisplayOrder());
        if (request.getActive()      != null) entity.setActive(request.getActive());
        if (request.getMetadata()    != null) entity.setMetadata(request.getMetadata());
        if (request.getEffectiveFrom()!= null) entity.setEffectiveFrom(request.getEffectiveFrom());
        if (request.getEffectiveTo() != null) entity.setEffectiveTo(request.getEffectiveTo());
        entity.setUpdatedBy(getCurrentUsername());

        ReferenceValue saved = referenceValueRepository.save(entity);
        log.info("UPDATE reference value typeCode={} code={}", typeCode, code);
        return toDto(saved);
    }

    /**
     * Soft-deactivates a reference value (sets {@code active = false}).
     * Idempotent: calling on an already-inactive value is a no-op (returns 204).
     *
     * @throws NotFoundException if no value exists with that typeCode + code
     */
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "referenceValues", allEntries = true),
            @CacheEvict(value = "referenceValue",  allEntries = true),
            @CacheEvict(value = "referenceTypes",  allEntries = true)
    })
    public void deactivate(String typeCode, String code) {
        ReferenceValue entity = referenceValueRepository.findByType_CodeAndCode(typeCode, code)
                .orElseThrow(() -> NotFoundException.forEntity("ReferenceValue", typeCode + "/" + code));

        entity.setActive(false);
        entity.setUpdatedBy(getCurrentUsername());
        referenceValueRepository.save(entity);
        log.info("DEACTIVATE reference value typeCode={} code={}", typeCode, code);
    }

    // ── Reference Type CRUD ───────────────────────────────────────────────────

    /**
     * Creates a new reference type.
     *
     * @throws BusinessException if a type with the same code already exists
     */
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "referenceTypes",  allEntries = true),
            @CacheEvict(value = "referenceValues", allEntries = true)
    })
    public ReferenceTypeDto createType(CreateReferenceTypeRequest request) {
        if (referenceTypeRepository.existsByCode(request.getCode())) {
            throw new BusinessException(ErrorCode.DUPLICATE_RESOURCE,
                    "Reference type '" + request.getCode() + "' already exists");
        }
        ReferenceType entity = new ReferenceType();
        entity.setCode(request.getCode());
        entity.setName(request.getName());
        entity.setDescription(request.getDescription());
        entity.setTooltip(request.getTooltip());
        entity.setDomain(request.getDomain());
        entity.setExternalSystem(request.getExternalSystem());
        entity.setExternalVersion(request.getExternalVersion());
        entity.setDisplayOrder(request.getDisplayOrder() != null ? request.getDisplayOrder() : 0);
        entity.setCreatedBy(getCurrentUsername());
        ReferenceType saved = referenceTypeRepository.save(entity);
        log.info("CREATE reference type code={}", request.getCode());
        return toTypeDto(saved);
    }

    /**
     * Updates mutable fields of an existing reference type (partial update).
     *
     * @throws NotFoundException if no type exists with the given code
     */
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "referenceTypes",  allEntries = true),
            @CacheEvict(value = "referenceValues", allEntries = true)
    })
    public ReferenceTypeDto updateType(String code, UpdateReferenceTypeRequest request) {
        ReferenceType entity = referenceTypeRepository.findByCode(code)
                .orElseThrow(() -> NotFoundException.forEntity("ReferenceType", code));
        // Explicit field-by-field mapping — OWASP A01: no mass assignment
        if (request.getName()           != null) entity.setName(request.getName());
        if (request.getDescription()    != null) entity.setDescription(request.getDescription());
        if (request.getTooltip()        != null) entity.setTooltip(request.getTooltip());
        if (request.getDomain()         != null) entity.setDomain(request.getDomain());
        if (request.getExternalVersion()!= null) entity.setExternalVersion(request.getExternalVersion());
        if (request.getDisplayOrder()   != null) entity.setDisplayOrder(request.getDisplayOrder());
        if (request.getActive()         != null) entity.setActive(request.getActive());
        entity.setUpdatedBy(getCurrentUsername());
        ReferenceType saved = referenceTypeRepository.save(entity);
        log.info("UPDATE reference type code={}", code);
        return toTypeDto(saved);
    }

    /**
     * Soft-deactivates a reference type (sets {@code active = false}).
     * Also busts the referenceValue cache because values filter by {@code rt.active = true}.
     * Idempotent — calling on an already-inactive type returns without error.
     *
     * @throws NotFoundException if no type exists with the given code
     */
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "referenceTypes",  allEntries = true),
            @CacheEvict(value = "referenceValues", allEntries = true),
            @CacheEvict(value = "referenceValue",  allEntries = true)
    })
    public void deactivateType(String code) {
        ReferenceType entity = referenceTypeRepository.findByCode(code)
                .orElseThrow(() -> NotFoundException.forEntity("ReferenceType", code));
        entity.setActive(false);
        entity.setUpdatedBy(getCurrentUsername());
        referenceTypeRepository.save(entity);
        log.info("DEACTIVATE reference type code={}", code);
    }

    // ── Bulk read endpoints ───────────────────────────────────────────────────

    /**
     * Returns values grouped by typeCode for a list of type codes.
     *
     * @param typeCodes 1–50 type codes (OWASP A03: IN-clause size cap)
     * @param activeOnly true = active + date-window; false = all (admin use)
     */
    @Cacheable(value = "bulkByCodes", key = "#typeCodes.toString() + ':' + #activeOnly")
    public Map<String, List<ReferenceValueDto>> getByCodes(List<String> typeCodes, boolean activeOnly) {
        validateBulkInput(typeCodes, "typeCodes");
        if (!activeOnly) {
            // OWASP A09: log access to all-status data (inactive records included)
            // "use of higher-risk functionality" must always be recorded
            log.info("PRIVILEGED_READ bulk by codes typeCodes={} activeOnly=false", typeCodes);
        }
        List<ReferenceValue> rows = activeOnly
                ? referenceValueRepository.findActiveByTypeCodeIn(typeCodes)
                : referenceValueRepository.findAllByTypeCodeIn(typeCodes);
        return groupByTypeCode(rows);
    }

    /**
     * Returns values grouped by typeCode for all types belonging to the given domains.
     *
     * @param domains 1–50 domain values (e.g. ["NCPDP", "GEOGRAPHY"])
     * @param activeOnly true = active + date-window; false = all (admin use)
     */
    @Cacheable(value = "bulkByDomains", key = "#domains.toString() + ':' + #activeOnly")
    public Map<String, List<ReferenceValueDto>> getByDomains(List<String> domains, boolean activeOnly) {
        validateBulkInput(domains, "domains");
        if (!activeOnly) {
            // OWASP A09: log access to all-status data (inactive records included)
            log.info("PRIVILEGED_READ bulk by domains domains={} activeOnly=false", domains);
        }
        List<ReferenceValue> rows = activeOnly
                ? referenceValueRepository.findActiveByDomainIn(domains)
                : referenceValueRepository.findAllByDomainIn(domains);
        return groupByTypeCode(rows);
    }

    /**
     * Returns values grouped by typeCode for the given type codes, filtered to those
     * whose effective window overlaps the specified date range.
     *
     * @param typeCodes  1–50 type codes
     * @param from       inclusive range start (OWASP A03: validated by Spring type conversion)
     * @param thru       inclusive range end
     * @param activeOnly true = active values only; false = all statuses
     */
    public Map<String, List<ReferenceValueDto>> getByCodesAndDateRange(
            List<String> typeCodes, LocalDate from, LocalDate thru, boolean activeOnly) {
        validateBulkInput(typeCodes, "typeCodes");
        validateDateRange(from, thru);
        return groupByTypeCode(
                referenceValueRepository.findByTypeCodeInAndDateRange(typeCodes, from, thru, activeOnly));
    }

    /**
     * Returns values grouped by typeCode for all types in the given domains, filtered
     * to those whose effective window overlaps the specified date range.
     *
     * @param domains    1–50 domain values
     * @param from       inclusive range start
     * @param thru       inclusive range end
     * @param activeOnly true = active values only; false = all statuses
     */
    public Map<String, List<ReferenceValueDto>> getByDomainsAndDateRange(
            List<String> domains, LocalDate from, LocalDate thru, boolean activeOnly) {
        validateBulkInput(domains, "domains");
        validateDateRange(from, thru);
        return groupByTypeCode(
                referenceValueRepository.findByDomainInAndDateRange(domains, from, thru, activeOnly));
    }

    // ── DTO mappers ───────────────────────────────────────────────────────────

    private ReferenceValueDto toDto(ReferenceValue rv) {
        return ReferenceValueDto.builder()
                .id(rv.getId())
                .typeCode(rv.getType().getCode())
                .code(rv.getCode())
                .name(rv.getName())
                .description(rv.getDescription())
                .tooltip(rv.getTooltip())
                .category(rv.getCategory())
                .externalCode(rv.getExternalCode())
                .metadata(rv.getMetadata())
                .displayOrder(rv.getDisplayOrder())
                .active(rv.isActive())
                .effectiveFrom(rv.getEffectiveFrom())
                .effectiveTo(rv.getEffectiveTo())
                .build();
    }

    private ReferenceTypeDto toTypeDto(ReferenceType rt) {
        return ReferenceTypeDto.builder()
                .id(rt.getId())
                .code(rt.getCode())
                .name(rt.getName())
                .description(rt.getDescription())
                .tooltip(rt.getTooltip())
                .domain(rt.getDomain())
                .externalSystem(rt.getExternalSystem())
                .externalVersion(rt.getExternalVersion())
                .displayOrder(rt.getDisplayOrder())
                .active(rt.isActive())
                .build();
    }

    // ── Security context ───────────────────────────────────────────────────────

    private String getCurrentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated()
                && !"anonymousUser".equals(auth.getName())) {
            return auth.getName();
        }
        return "system";
    }

    // ── Guards ────────────────────────────────────────────────────────────────

    private void validateMetadataSize(int keyCount) {
        if (keyCount > METADATA_MAX_KEYS) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "metadata must not contain more than " + METADATA_MAX_KEYS + " top-level keys");
        }
    }

    /**
     * Groups a flat list of values into a map keyed by typeCode, preserving display order.
     * Uses LinkedHashMap to keep the insertion order produced by the repository's ORDER BY clause.
     */
    private Map<String, List<ReferenceValueDto>> groupByTypeCode(List<ReferenceValue> rows) {
        return rows.stream()
                .collect(Collectors.groupingBy(
                        rv -> rv.getType().getCode(),
                        LinkedHashMap::new,
                        Collectors.mapping(this::toDto, Collectors.toList())));
    }

    /**
     * OWASP A03: caps IN-clause list size to prevent unbounded DB queries.
     * An empty list is also rejected — it would produce a JPQL syntax error (IN ()).
     */
    private void validateBulkInput(List<String> items, String fieldName) {
        if (items == null || items.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    fieldName + " must contain at least one value");
        }
        if (items.size() > 50) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    fieldName + " must not contain more than 50 items per request");
        }
    }

    /**
     * Validates that the date range is logically consistent.
     * Spring's @DateTimeFormat ensures both params are already valid LocalDate instances
     * before this runs (OWASP A03 type-conversion gate at the controller layer).
     */
    private void validateDateRange(LocalDate from, LocalDate thru) {
        if (from.isAfter(thru)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "'from' date must not be after 'thru' date (from=" + from + ", thru=" + thru + ")");
        }
    }

    // ── IAM resource filtering ─────────────────────────────────────────────────

    /**
     * Filters reference value DTOs based on the IAM resource inclusion/exclusion rules.
     * Applied AFTER the cache to avoid per-user cache fragmentation.
     */
    public List<ReferenceValueDto> filterValuesByResource(List<ReferenceValueDto> values) {
        IamAuthorizationResponse iamResponse = getIamAuthorizationResponse();
        if (iamResponse == null || iamResponse.resource() == null) {
            return values;
        }
        return values.stream()
                .filter(v -> iamResponse.isTypeAllowed(v.typeCode()))
                .toList();
    }

    /**
     * Filters reference type DTOs based on the IAM resource inclusion/exclusion rules.
     */
    public List<ReferenceTypeDto> filterTypesByResource(List<ReferenceTypeDto> types) {
        IamAuthorizationResponse iamResponse = getIamAuthorizationResponse();
        if (iamResponse == null || iamResponse.resource() == null) {
            return types;
        }
        return types.stream()
                .filter(t -> iamResponse.isTypeAllowed(t.code()))
                .toList();
    }

    /**
     * Filters a grouped map of values by removing type codes not allowed by IAM.
     */
    public Map<String, List<ReferenceValueDto>> filterGroupedByResource(
            Map<String, List<ReferenceValueDto>> grouped) {
        IamAuthorizationResponse iamResponse = getIamAuthorizationResponse();
        if (iamResponse == null || iamResponse.resource() == null) {
            return grouped;
        }
        return grouped.entrySet().stream()
                .filter(e -> iamResponse.isTypeAllowed(e.getKey()))
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        Map.Entry::getValue,
                        (a, b) -> a,
                        LinkedHashMap::new));
    }

    /**
     * Checks if a single type code is allowed by the current user's IAM resource filter.
     * Throws NotFoundException if the type is filtered out — prevents information leakage.
     */
    public void checkTypeAllowed(String typeCode) {
        IamAuthorizationResponse iamResponse = getIamAuthorizationResponse();
        if (iamResponse != null && iamResponse.resource() != null
                && !iamResponse.isTypeAllowed(typeCode)) {
            throw NotFoundException.forEntity("ReferenceValue", typeCode);
        }
    }

    private IamAuthorizationResponse getIamAuthorizationResponse() {
        ServletRequestAttributes attrs =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs == null) {
            return null;
        }
        HttpServletRequest request = attrs.getRequest();
        return (IamAuthorizationResponse) request.getAttribute(
                IamAuthorizationFilter.IAM_AUTHORIZATION_ATTRIBUTE);
    }
}
