package com.siabotix.referenceservice.exception;

/**
 * FUTURE (Feign client) — Thrown when a downstream service call fails.
 *
 * <p>This class is a stub. It will be fully implemented when a Feign client is introduced.
 *
 * <p>Activation steps:
 * <ol>
 *   <li>Add {@code spring-cloud-starter-openfeign} to {@code build.gradle.kts}</li>
 *   <li>Add Spring Cloud BOM to {@code dependencyManagement}</li>
 *   <li>Implement {@code client/FeignErrorDecoder} to throw this exception</li>
 *   <li>Add {@code @ExceptionHandler(DownstreamException.class)} to {@code GlobalExceptionHandler}</li>
 * </ol>
 *
 * <p>Error code mapping:
 * <ul>
 *   <li>{@link ErrorCode#DOWNSTREAM_ERROR} (502) — downstream returned 4xx/5xx</li>
 *   <li>{@link ErrorCode#DOWNSTREAM_TIMEOUT} (504) — read/connection timeout</li>
 *   <li>{@link ErrorCode#DOWNSTREAM_UNAVAILABLE} (503) — circuit breaker open / connection refused</li>
 * </ul>
 */
public class DownstreamException extends BaseApplicationException {

    // TODO (FUTURE — Feign): implement when FeignErrorDecoder is added
    public DownstreamException(ErrorCode errorCode, String clientSafeMessage) {
        super(errorCode, clientSafeMessage);
    }

    public DownstreamException(ErrorCode errorCode, String clientSafeMessage, Throwable cause) {
        super(errorCode, clientSafeMessage, cause);
    }
}
