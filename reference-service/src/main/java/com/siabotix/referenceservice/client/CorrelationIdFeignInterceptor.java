package com.siabotix.referenceservice.client;

/**
 * FUTURE (Feign client) — Forwards tracing headers on every outbound Feign call.
 *
 * <p>This class is a stub. It will be fully implemented when a Feign client is introduced.
 *
 * <p>Activation steps:
 * <ol>
 *   <li>Add to {@code build.gradle.kts}:
 *       {@code implementation("org.springframework.cloud:spring-cloud-starter-openfeign")}</li>
 *   <li>Add Spring Cloud BOM to {@code dependencyManagement} block</li>
 *   <li>Add {@code @EnableFeignClients} to {@code ReferenceServiceApplication} or a {@code @Configuration}</li>
 *   <li>Register this interceptor in {@link FeignConfig}</li>
 * </ol>
 *
 * <p>Design rules:
 * <ul>
 *   <li>Implements {@code feign.RequestInterceptor} — NOT {@code ClientHttpRequestInterceptor}
 *       (that is for RestTemplate/RestClient; Feign has its own interceptor interface)</li>
 *   <li>Reads {@code correlationId} from {@code MDC} and sets as {@code X-Correlation-ID} header</li>
 *   <li>Reads {@code clientRefId} from {@code MDC}; only forwards if non-null
 *       (skip for server-to-server calls without session context)</li>
 *   <li>Never generate or modify correlation IDs — only forward what was set by
 *       {@link com.siabotix.referenceservice.filter.CorrelationIdFilter}</li>
 * </ul>
 */
// TODO (FUTURE — Feign): uncomment and implement when spring-cloud-starter-openfeign is added
// @Component
// public class CorrelationIdFeignInterceptor implements feign.RequestInterceptor {
//
//     @Override
//     public void apply(feign.RequestTemplate template) {
//         String correlationId = MDC.get(CorrelationIdFilter.MDC_CORRELATION_ID);
//         if (correlationId != null) {
//             template.header(CorrelationIdFilter.CORRELATION_ID_HEADER, correlationId);
//         }
//         String clientRefId = MDC.get(CorrelationIdFilter.MDC_CLIENT_REF_ID);
//         if (clientRefId != null) {
//             template.header(CorrelationIdFilter.CLIENT_REF_ID_HEADER, clientRefId);
//         }
//     }
// }
public class CorrelationIdFeignInterceptor {
    // Stub — see Javadoc for activation instructions
}
