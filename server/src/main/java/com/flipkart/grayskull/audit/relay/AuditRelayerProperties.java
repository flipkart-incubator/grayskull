package com.flipkart.grayskull.audit.relay;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Settings of the audit outbox relayer job. The cron itself is {@code grayskull.audit.relayer.cron}
 * (default every minute).
 */
@Data
@Validated
@ConfigurationProperties(prefix = "grayskull.audit.relayer")
public class AuditRelayerProperties {

    /** Turns the job off without a deploy. */
    private boolean enabled = true;

    /** Entries read and inserted per batch; 0 would mean no limit in MongoDB, so it is rejected. */
    @Positive
    private int batchSize = 100;

    /** Stop draining after this long; must stay below {@link #lockAtMostFor}. */
    @NotNull
    private Duration maxRuntime = Duration.ofMinutes(5);

    /**
     * How long the ShedLock lock is held at most if the pod dies mid-run. Read by the job's {@code @SchedulerLock}
     * as {@code grayskull.audit.relayer.lock-at-most-for} (default PT6M).
     */
    @NotNull
    private Duration lockAtMostFor = Duration.ofMinutes(6);

    /**
     * How often an entry may fail to insert on its own (over separate runs) before it is parked as FAILED.
     * Healthy entries behind it keep draining meanwhile.
     */
    @Positive
    private int maxRetries = 3;

    /** How long SYNCED entries stay in the outbox. */
    @NotNull
    private Duration purgeAfter = Duration.ofDays(30);

    /** Runs must not outlive the lock, or two pods could drain at once. */
    @AssertTrue(message = "grayskull.audit.relayer.max-runtime must be shorter than lock-at-most-for")
    public boolean isMaxRuntimeBelowLock() {
        return maxRuntime == null || lockAtMostFor == null || maxRuntime.compareTo(lockAtMostFor) < 0;
    }
}
