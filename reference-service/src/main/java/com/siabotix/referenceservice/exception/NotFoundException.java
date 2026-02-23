package com.siabotix.referenceservice.exception;

/**
 * Phase 2 — Thrown when a requested resource does not exist.
 *
 * <p>Maps to HTTP 404 ({@link ErrorCode#RESOURCE_NOT_FOUND}).
 * Use the factory methods instead of the constructor directly for consistent messaging.
 *
 * <p>Examples:
 * <pre>{@code
 * throw NotFoundException.forEntity("ReferenceType", typeCode);
 * throw NotFoundException.forField("ReferenceValue", "code", code);
 * }</pre>
 */
public class NotFoundException extends BaseApplicationException {

    private NotFoundException(String message) {
        super(ErrorCode.RESOURCE_NOT_FOUND, message);
    }

    /**
     * Use when the entity is identified by a single ID or code.
     *
     * @param entityName human-readable entity name (e.g. "ReferenceType")
     * @param id         the identifier that was not found
     */
    public static NotFoundException forEntity(String entityName, Object id) {
        return new NotFoundException(entityName + " not found: " + id);
    }

    /**
     * Use when the lookup was by a specific field value.
     *
     * @param entityName human-readable entity name
     * @param fieldName  the field used for lookup (e.g. "code")
     * @param value      the value that was not found
     */
    public static NotFoundException forField(String entityName, String fieldName, Object value) {
        return new NotFoundException(entityName + " not found with " + fieldName + ": " + value);
    }
}
