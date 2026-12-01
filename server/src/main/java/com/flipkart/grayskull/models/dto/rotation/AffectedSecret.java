package com.flipkart.grayskull.models.dto.rotation;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import java.time.Instant;

/** Secret covered by a changed policy, with its hard expiry under the new values. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record AffectedSecret(String name, Instant hardExpiryAt) {
}
