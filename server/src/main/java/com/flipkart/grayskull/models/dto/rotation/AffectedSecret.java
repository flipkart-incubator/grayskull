package com.flipkart.grayskull.models.dto.rotation;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import java.time.Instant;

/**
 * A secret whose effective policy may change because of an update or soft delete, with its hard expiry under the
 * new effective values. {@code hardExpiryAt} is null if no max_lifetime_days applies to the secret.
 */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record AffectedSecret(String name, Instant hardExpiryAt) {
}
