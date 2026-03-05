package com.siabotix.referenceservice.config;

import com.siabotix.referenceservice.client.CorrelationIdFeignInterceptor;
import com.siabotix.referenceservice.client.FeignErrorDecoder;
import feign.Request;
import feign.RequestInterceptor;
import feign.codec.ErrorDecoder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.TimeUnit;

/**
 * Global Feign configuration registering cross-cutting concerns for all Feign clients.
 *
 * <p>Registers:
 * <ul>
 *   <li>{@link CorrelationIdFeignInterceptor} — forwards tracing headers + JWT</li>
 *   <li>{@link FeignErrorDecoder} — translates HTTP errors to domain exceptions</li>
 *   <li>{@link Request.Options} — explicit connection (5s) and read (30s) timeouts</li>
 * </ul>
 */
@Configuration
public class FeignConfig {

    @Bean
    public RequestInterceptor correlationIdFeignInterceptor() {
        return new CorrelationIdFeignInterceptor();
    }

    @Bean
    public ErrorDecoder feignErrorDecoder() {
        return new FeignErrorDecoder();
    }

    @Bean
    public Request.Options requestOptions() {
        return new Request.Options(5, TimeUnit.SECONDS, 30, TimeUnit.SECONDS, true);
    }
}
