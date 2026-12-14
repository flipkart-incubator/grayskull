package com.flipkart.grayskull.valuereuse;

public enum KeyState {
    /** Used for new fingerprints. */
    ACTIVE,
    /** Only used to check fingerprints made while it was active. */
    RETIRED
}
