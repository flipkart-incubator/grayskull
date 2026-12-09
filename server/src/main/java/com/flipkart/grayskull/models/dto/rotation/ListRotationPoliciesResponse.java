package com.flipkart.grayskull.models.dto.rotation;

import java.util.List;

/** One page of rotation policies and the total number that match. */
public record ListRotationPoliciesResponse(List<RotationPolicyResponse> policies, long total) {
}
