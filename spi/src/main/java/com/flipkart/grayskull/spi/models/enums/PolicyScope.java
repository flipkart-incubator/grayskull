package com.flipkart.grayskull.spi.models.enums;

/** Policy level; SECRET overrides PROJECT, which overrides GLOBAL. */
public enum PolicyScope {
    GLOBAL,
    PROJECT,
    SECRET
}
