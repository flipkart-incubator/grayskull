package com.flipkart.grayskull.spi.models.enums;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PolicyEnumsTest {

    @Test
    void scopesAreOrderedFromBroadestToNarrowest() {
        assertArrayEquals(new PolicyScope[]{PolicyScope.GLOBAL, PolicyScope.PROJECT, PolicyScope.SECRET}, PolicyScope.values());
        assertEquals(PolicyScope.SECRET, PolicyScope.valueOf("SECRET"));
    }

    @Test
    void states() {
        assertArrayEquals(new PolicyState[]{PolicyState.ACTIVE, PolicyState.DISABLED}, PolicyState.values());
        assertEquals(PolicyState.DISABLED, PolicyState.valueOf("DISABLED"));
    }
}
