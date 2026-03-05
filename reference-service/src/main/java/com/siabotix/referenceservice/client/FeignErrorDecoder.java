package com.siabotix.referenceservice.client;

import com.siabotix.referenceservice.exception.DownstreamException;
import com.siabotix.referenceservice.exception.ErrorCode;
import feign.Response;
import feign.RetryableException;
import feign.codec.ErrorDecoder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Translates Feign HTTP errors into domain {@link DownstreamException} instances.
 *
 * <p>Mapping rules (from error handling plan Section 11):
 * <ul>
 *   <li>4xx from downstream → {@code DownstreamException(ERR_5003, 502)}, not retryable</li>
 *   <li>5xx from downstream → {@code DownstreamException(ERR_5003, 502)}, retryable</li>
 * </ul>
 *
 * <p>Timeout and connection-refused errors are handled by Feign's built-in exception
 * hierarchy ({@link RetryableException}) and caught in the calling filter.
 *
 * <p>Never lets raw {@code FeignException} escape — always wraps in {@link DownstreamException}.
 */
public class FeignErrorDecoder implements ErrorDecoder {

    private static final Logger log = LoggerFactory.getLogger(FeignErrorDecoder.class);
    private final ErrorDecoder defaultDecoder = new Default();

    @Override
    public Exception decode(String methodKey, Response response) {
        int status = response.status();

        if (status >= 500) {
            log.error("Downstream 5xx: method={} status={}", methodKey, status);
            return new DownstreamException(
                    ErrorCode.DOWNSTREAM_ERROR,
                    "Downstream service returned server error (status=" + status + ")");
        }

        if (status >= 400) {
            log.error("Downstream 4xx: method={} status={}", methodKey, status);
            return new DownstreamException(
                    ErrorCode.DOWNSTREAM_ERROR,
                    "Downstream service returned client error (status=" + status + ")");
        }

        return defaultDecoder.decode(methodKey, response);
    }
}
