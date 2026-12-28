package com.flipkart.grayskull.app.telemetry;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flipkart.grayskull.app.audit.AuditProperties;
import com.flipkart.grayskull.spi.SightingRecorder;
import com.flipkart.grayskull.spi.repositories.SecretRepository;
import com.flipkart.grayskull.spi.repositories.SightingRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.sql.SQLException;

@Configuration
@EnableConfigurationProperties(TelemetryProperties.class)
public class TelemetryConfiguration {

    @Bean
    @Primary
    public SightingRecorder derbySightingRecorder(AuditProperties auditProperties, TelemetryProperties properties,
                                                  ObjectMapper objectMapper, MeterRegistry meterRegistry) throws SQLException {
        return new DerbySightingRecorder(auditProperties, properties, objectMapper, meterRegistry);
    }

    @Bean
    public SightingCheckpointStore sightingCheckpointStore(MongoTemplate mongoTemplate) {
        return new MongoSightingCheckpointStore(mongoTemplate);
    }

    @Bean
    public SightingFlusher sightingFlusher(AuditProperties auditProperties, TelemetryProperties properties,
                                           ObjectMapper objectMapper, SightingCheckpointStore checkpointStore,
                                           SecretRepository secretRepository, SightingRepository sightingRepository,
                                           MeterRegistry meterRegistry) throws SQLException {
        return new SightingFlusher(auditProperties, properties, objectMapper, checkpointStore, secretRepository,
                sightingRepository, meterRegistry);
    }

    @Bean
    public SightingFlushScheduler sightingFlushScheduler(SightingFlusher flusher, MeterRegistry meterRegistry) {
        return new SightingFlushScheduler(flusher, meterRegistry);
    }
}
