package com.siabotix.referenceservice.config;

/**
 * FUTURE (Feign client) — Global Feign configuration.
 *
 * <p>This class is a stub. It will be fully implemented when a Feign client is introduced.
 *
 * <p>Activation steps:
 * <ol>
 *   <li>Add to {@code build.gradle.kts}:
 *       {@code implementation("org.springframework.cloud:spring-cloud-starter-openfeign")}
 *       {@code implementation("org.springframework.cloud:spring-cloud-starter-circuitbreaker-resilience4j")}</li>
 *   <li>Add Spring Cloud BOM to {@code dependencyManagement}:
 *       {@code mavenBom("org.springframework.cloud:spring-cloud-dependencies:2024.0.x")}</li>
 *   <li>Add {@code @EnableFeignClients(basePackages = "com.siabotix.referenceservice.client")}
 *       to {@code ReferenceServiceApplication}</li>
 * </ol>
 *
 * <p>What this config registers (when implemented):
 * <ul>
 *   <li>{@link com.siabotix.referenceservice.client.CorrelationIdFeignInterceptor} — forwards tracing headers</li>
 *   <li>{@link com.siabotix.referenceservice.client.FeignErrorDecoder} — translates HTTP errors to domain exceptions</li>
 *   <li>{@code Request.Options} — explicit connection timeout (5s) and read timeout (30s);
 *       never rely on default unlimited timeouts</li>
 * </ul>
 */
// TODO (FUTURE — Feign): uncomment and implement when spring-cloud-starter-openfeign is added
// @Configuration
// public class FeignConfig {
//
//     @Bean
//     public CorrelationIdFeignInterceptor correlationIdFeignInterceptor() {
//         return new CorrelationIdFeignInterceptor();
//     }
//
//     @Bean
//     public FeignErrorDecoder feignErrorDecoder() {
//         return new FeignErrorDecoder();
//     }
//
//     @Bean
//     public Request.Options requestOptions() {
//         return new Request.Options(5, TimeUnit.SECONDS, 30, TimeUnit.SECONDS, true);
//     }
// }
public class FeignConfig {
    // Stub — see Javadoc for activation instructions
}
