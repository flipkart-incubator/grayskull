package com.flipkart.grayskull.audit.relay;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.validation.ValidationAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class AuditRelayerPropertiesTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void defaults_areValid() {
        assertThat(validator.validate(new AuditRelayerProperties())).isEmpty();
    }

    @Test
    void zeroBatchSize_isRejected_becauseMongoTreatsLimitZeroAsNoLimit() {
        AuditRelayerProperties properties = new AuditRelayerProperties();
        properties.setBatchSize(0);

        assertThat(validator.validate(properties)).extracting(v -> v.getPropertyPath().toString()).containsExactly("batchSize");
    }

    @Test
    void zeroMaxRetries_isRejected() {
        AuditRelayerProperties properties = new AuditRelayerProperties();
        properties.setMaxRetries(0);

        assertThat(validator.validate(properties)).extracting(v -> v.getPropertyPath().toString()).containsExactly("maxRetries");
    }

    @Test
    void maxRuntime_mustBeShorterThanTheLock() {
        AuditRelayerProperties properties = new AuditRelayerProperties();
        properties.setMaxRuntime(Duration.ofMinutes(6));

        assertThat(validator.validate(properties)).extracting(v -> v.getPropertyPath().toString()).containsExactly("maxRuntimeBelowLock");

        properties.setLockAtMostFor(Duration.ofMinutes(10));
        assertThat(validator.validate(properties)).isEmpty();
    }

    @Test
    void invalidSettings_failTheStartup() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(EnableProperties.class);

        runner.withPropertyValues("grayskull.audit.relayer.batch-size=0").run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("grayskull.audit.relayer.max-runtime=PT6M").run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("grayskull.audit.relayer.max-runtime=PT6M", "grayskull.audit.relayer.lock-at-most-for=PT10M")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @EnableConfigurationProperties(AuditRelayerProperties.class)
    static class EnableProperties {
    }
}
