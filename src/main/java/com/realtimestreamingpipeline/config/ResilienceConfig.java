package com.realtimestreamingpipeline.config;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
public class ResilienceConfig {

    @Value("${upload.multipart.max-concurrent}")
    private int maxConcurrent;

    @Bean
    public BulkheadRegistry bulkheadRegistry() {
        BulkheadConfig config = BulkheadConfig.custom()
                .maxConcurrentCalls(maxConcurrent)
                .maxWaitDuration(Duration.ofSeconds(5))
                .build();
        return BulkheadRegistry.of(config);
    }

    @Bean
    public Bulkhead uploadBulkhead(BulkheadRegistry registry) {
        return registry.bulkhead("upload");
    }
}
