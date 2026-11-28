package com.flipkart.grayskull.spi.models.enums;

/**
 * Level a rotation policy applies at. When resolving the policy of a secret, SECRET overrides PROJECT, which
 * overrides GLOBAL.
 */
public enum PolicyScope {
    GLOBAL,
    PROJECT,
    SECRET
}
