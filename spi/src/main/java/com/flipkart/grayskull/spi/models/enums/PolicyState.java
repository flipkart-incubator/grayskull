package com.flipkart.grayskull.spi.models.enums;

/**
 * State of a rotation policy. Only ACTIVE policies take part in resolution. DISABLED means soft-deleted.
 */
public enum PolicyState {
    ACTIVE,
    DISABLED
}
