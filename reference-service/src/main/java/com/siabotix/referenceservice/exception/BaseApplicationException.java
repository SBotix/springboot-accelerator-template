package com.siabotix.referenceservice.exception;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Phase 2 — Abstract base for all application domain exceptions.
 *
 * <p>Carries an {@link ErrorCode} (HTTP status + internal code), a client-safe message,
 * and an optional metadata map. Metadata is used for structured logging only and must
 * never be included in the API response body.
 *
 * <p>Usage:
 * <pre>{@code
 * throw new NotFoundException(ErrorCode.RESOURCE_NOT_FOUND, "Reference type not found")
 *         .withMeta("type", type);
 * }</pre>
 */
public abstract class BaseApplicationException extends RuntimeException {

    private final ErrorCode errorCode;
    private final Map<String, Object> meta = new HashMap<>();

    protected BaseApplicationException(ErrorCode errorCode, String clientSafeMessage) {
        super(clientSafeMessage);
        this.errorCode = errorCode;
    }

    protected BaseApplicationException(ErrorCode errorCode, String clientSafeMessage, Throwable cause) {
        super(clientSafeMessage, cause);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    /** Returns an unmodifiable view of the metadata map (for logging only). */
    public Map<String, Object> getMeta() {
        return Collections.unmodifiableMap(meta);
    }

    /**
     * Fluent builder to attach diagnostic metadata. Logged but never sent to the client.
     *
     * @param key   metadata key
     * @param value metadata value
     * @return this exception for chaining
     */
    @SuppressWarnings("unchecked")
    public <T extends BaseApplicationException> T withMeta(String key, Object value) {
        meta.put(key, value);
        return (T) this;
    }
}
