package com.flipkart.grayskull.spimpl.telemetry;

import com.flipkart.grayskull.spi.SightingRecorder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The derby-backed recorder is {@code @Primary}, so it wins when present. */
@Configuration
public class NoOpSightingConfiguration {

    @Bean
    public SightingRecorder noOpSightingRecorder() {
        return new NoOpSightingRecorder();
    }
}
