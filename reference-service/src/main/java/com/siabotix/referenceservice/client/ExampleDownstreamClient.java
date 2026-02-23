package com.siabotix.referenceservice.client;

/**
 * FUTURE (Feign client) — Template showing the Feign client pattern.
 *
 * <p>Rename/replace this class with the actual downstream service client when a
 * downstream API call is introduced. One {@code @FeignClient} interface per downstream service.
 *
 * <p>Pattern:
 * <pre>{@code
 * @FeignClient(
 *     name = "example-service",
 *     url  = "${clients.example-service.url}",
 *     configuration = FeignConfig.class
 * )
 * public interface ExampleDownstreamClient {
 *
 *     @GetMapping("/api/v1/something/{id}")
 *     SomethingDto getSomething(@PathVariable("id") Long id);
 * }
 * }</pre>
 *
 * <p>The {@code url} property is externalised to {@code application.yaml}:
 * <pre>{@code
 * clients:
 *   example-service:
 *     url: http://example-service:8080
 * }</pre>
 *
 * <p>All errors from this client are intercepted by {@link FeignErrorDecoder}
 * and translated to {@link com.siabotix.referenceservice.exception.DownstreamException}.
 */
// TODO (FUTURE — Feign): replace with actual Feign client interface
public interface ExampleDownstreamClient {
    // Stub — see Javadoc for activation instructions
}
