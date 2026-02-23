package com.siabotix.referenceservice.client;

import com.siabotix.referenceservice.exception.DownstreamException;
import com.siabotix.referenceservice.exception.ErrorCode;

/**
 * FUTURE (Feign client) — Translates Feign HTTP errors to domain exceptions.
 *
 * <p>This class is a stub. It will be fully implemented when a Feign client is introduced.
 *
 * <p>Activation steps:
 * <ol>
 *   <li>Add {@code spring-cloud-starter-openfeign} to {@code build.gradle.kts}</li>
 *   <li>Register this decoder as a {@code @Bean} in {@link FeignConfig}</li>
 * </ol>
 *
 * <p>Mapping rules (from error handling plan Section 11):
 * <ul>
 *   <li>4xx from downstream (caller bug) → {@code DownstreamException(ERR_5003, 502)}, log ERROR, no retry</li>
 *   <li>5xx from downstream → {@code DownstreamException(ERR_5003, 502)}, log ERROR, {@code retryable: true}</li>
 *   <li>Timeout → {@code DownstreamException(ERR_5004, 504)}, log ERROR</li>
 *   <li>Connection refused / circuit open → {@code DownstreamException(ERR_5005, 503)}, log ERROR</li>
 * </ul>
 *
 * <p>Never let raw {@code FeignException} escape this class — always wrap in {@link DownstreamException}.
 */
// TODO (FUTURE — Feign): uncomment and implement when spring-cloud-starter-openfeign is added
// @Component
// public class FeignErrorDecoder implements feign.codec.ErrorDecoder {
//
//     private final feign.codec.ErrorDecoder defaultDecoder = new Default();
//
//     @Override
//     public Exception decode(String methodKey, feign.Response response) {
//         // implement mapping
//     }
// }
public class FeignErrorDecoder {
    // Stub — see Javadoc for activation instructions
}
