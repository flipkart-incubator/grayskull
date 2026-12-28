package com.flipkart.grayskull.service.utils;

import com.flipkart.grayskull.spi.models.SightingEvent.Caller;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class WorkloadHeaderTest {

    @Test
    void podHeaderIsSplitIntoClusterNamespaceKindAndName() {
        WorkloadHeader header = WorkloadHeader.parse("v1::hyd-prod::payments::Deployment::payment-api");
        assertEquals(Caller.SDK_POD, header.caller());
        assertEquals("hyd-prod", header.cluster());
        assertEquals("payments", header.ns());
        assertEquals("Deployment", header.kind());
        assertEquals("payment-api", header.name());
    }

    @Test
    void incompleteHeaderIsKeptAsSent() {
        WorkloadHeader header = WorkloadHeader.parse("v1::hyd-prod::payments::DaemonSet");
        assertEquals(Caller.SDK_POD, header.caller());
        assertEquals("DaemonSet", header.kind());
        assertNull(header.name());
    }

    @Test
    void anythingElseIsAVmHostname() {
        WorkloadHeader header = WorkloadHeader.parse("vm-host-1");
        assertEquals(Caller.SDK_VM, header.caller());
        assertEquals("vm-host-1", header.vmHost());
    }

    @Test
    void noHeaderIsARawApiCaller() {
        assertEquals(Caller.API, WorkloadHeader.parse(null).caller());
        assertEquals(Caller.API, WorkloadHeader.parse("  ").caller());
    }

    @Test
    void blankPartsBecomeNull() {
        WorkloadHeader header = WorkloadHeader.parse("v1::c:: ::Deployment::app");
        assertNull(header.ns());
        assertEquals("app", header.name());
    }
}
