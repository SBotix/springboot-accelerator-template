package com.siabotix.referenceservice.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.annotation.EnableAsync;

import java.util.concurrent.Executor;

/**
 * Phase 4 — Configures async execution with MDC propagation.
 *
 * <p>Required by {@code AuditService.saveAsync()} in the audit-library. Without this config,
 * {@code correlationId} and {@code clientRefId} will be blank on all audit log lines because
 * MDC is thread-local and does not cross to background threads automatically.
 *
 * <p>Strategy: wrap the {@code ThreadPoolTaskExecutor} with a {@code TaskDecorator} that
 * copies the MDC snapshot from the calling (HTTP) thread to the child thread before
 * execution, then restores and clears it in a {@code finally} block.
 *
 * <p>Spring Boot 3.5 note: the auto-configured executor bean is named
 * {@code applicationTaskExecutor} only (the {@code taskExecutor} alias was removed).
 * Use plain {@code @Async} without a qualifier — Spring resolves it automatically.
 *
 * <p>Implements {@code AsyncConfigurer} directly — {@code AsyncConfigurerSupport} was
 * deprecated in Spring Framework 6.0 (Spring Boot 3.x).
 */
@Configuration
@EnableAsync
public class AsyncConfig implements AsyncConfigurer {

    @Override
    public Executor getAsyncExecutor() {
        // TODO (Phase 4): implement
        //   ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        //   executor.setCorePoolSize(4);
        //   executor.setMaxPoolSize(10);
        //   executor.setQueueCapacity(100);
        //   executor.setThreadNamePrefix("async-");
        //   executor.setTaskDecorator(runnable -> {
        //       Map<String, String> mdcCopy = MDC.getCopyOfContextMap();
        //       return () -> {
        //           try {
        //               if (mdcCopy != null) MDC.setContextMap(mdcCopy);
        //               runnable.run();
        //           } finally {
        //               MDC.clear();
        //           }
        //       };
        //   });
        //   executor.initialize();
        //   return executor;
        // TODO (Phase 4): implement MDC-propagating executor
        // Return null to use Spring Boot's default applicationTaskExecutor until Phase 4
        return null;
    }
}
