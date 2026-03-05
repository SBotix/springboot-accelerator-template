package com.siabotix.referenceservice.client;

import com.siabotix.referenceservice.config.FeignConfig;
import com.siabotix.referenceservice.security.iam.IamAuthorizationResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Feign client for the IAM Authorization API.
 *
 * <p>The base URL is configured via {@code security.iam.base-url} in
 * {@code application.yaml} and resolved through {@link com.siabotix.referenceservice.security.SecurityProperties}.
 *
 * <p>Cross-cutting concerns applied via {@link FeignConfig}:
 * <ul>
 *   <li>Correlation header propagation ({@link CorrelationIdFeignInterceptor})</li>
 *   <li>Error-to-DownstreamException mapping ({@link FeignErrorDecoder})</li>
 *   <li>Connection (5s) and read (30s) timeouts</li>
 * </ul>
 */
@FeignClient(
        name = "iam-service",
        url = "${security.iam.base-url}",
        configuration = FeignConfig.class
)
public interface IamFeignClient {

    @GetMapping("/authorize")
    IamAuthorizationResponse authorize(@RequestParam("email") String email);
}
