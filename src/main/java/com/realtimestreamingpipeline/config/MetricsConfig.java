package com.realtimestreamingpipeline.config;

import com.realtimestreamingpipeline.service.TranscodeQueueService;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "worker.polling.enabled", havingValue = "true", matchIfMissing = true)
public class MetricsConfig {

    public MetricsConfig(MeterRegistry registry, TranscodeQueueService queueService) {
        Gauge.builder("sqs.queue.depth", queueService, TranscodeQueueService::getQueueDepth)
                .description("Current depth of the transcode queue")
                .tag("queue", "transcode")
                .register(registry);
    }
}
