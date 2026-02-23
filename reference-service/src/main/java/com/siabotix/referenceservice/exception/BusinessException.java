package com.siabotix.referenceservice.exception;

/**
 * Phase 2 — Thrown for domain/business rule violations.
 *
 * <p>Use with {@link ErrorCode#BUSINESS_RULE_VIOLATION} (422) for domain rule failures
 * or {@link ErrorCode#DUPLICATE_RESOURCE} (409) for conflict scenarios.
 *
 * <p>Examples:
 * <pre>{@code
 * throw new BusinessException(ErrorCode.DUPLICATE_RESOURCE, "Reference code already exists")
 *         .withMeta("code", request.getCode());
 *
 * throw new BusinessException(ErrorCode.BUSINESS_RULE_VIOLATION, "Cannot deactivate the last active reference value");
 * }</pre>
 */
public class BusinessException extends BaseApplicationException {

    public BusinessException(ErrorCode errorCode, String clientSafeMessage) {
        super(errorCode, clientSafeMessage);
    }

    public BusinessException(ErrorCode errorCode, String clientSafeMessage, Throwable cause) {
        super(errorCode, clientSafeMessage, cause);
    }
}
