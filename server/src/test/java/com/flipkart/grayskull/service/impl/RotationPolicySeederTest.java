package com.flipkart.grayskull.service.impl;

import com.flipkart.grayskull.configuration.properties.ReadOnlyAppProperties;
import com.flipkart.grayskull.service.interfaces.RotationPolicyService;
import com.flipkart.grayskull.spi.RotationPolicySupport;
import com.flipkart.grayskull.spi.models.rotation.RotationPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;

import static org.mockito.Mockito.*;

class RotationPolicySeederTest {

    private final RotationPolicySupport support = mock(RotationPolicySupport.class);
    private final RotationPolicyService service = mock(RotationPolicyService.class);
    private final ReadOnlyAppProperties readOnly = new ReadOnlyAppProperties();
    private final RotationPolicySeeder seeder = new RotationPolicySeeder(support, service, readOnly);

    private final RotationPolicy inserted = RotationPolicy.builder().policyId("inserted").build();
    private final RotationPolicy existing = RotationPolicy.builder().policyId("existing").build();
    private final RotationPolicy raced = RotationPolicy.builder().policyId("raced").build();
    private final RotationPolicy broken = RotationPolicy.builder().policyId("broken").build();

    @Test
    void seedsEveryDefault_andKeepsGoingAfterFailures() {
        when(support.globalDefaults()).thenReturn(List.of(inserted, existing, raced, broken));
        when(service.seedGlobalPolicy(inserted)).thenReturn(true);
        when(service.seedGlobalPolicy(existing)).thenReturn(false);
        when(service.seedGlobalPolicy(raced)).thenThrow(new DuplicateKeyException("dup"));
        when(service.seedGlobalPolicy(broken)).thenThrow(new IllegalStateException("db down"));

        seeder.run(null);

        verify(service).seedGlobalPolicy(inserted);
        verify(service).seedGlobalPolicy(existing);
        verify(service).seedGlobalPolicy(raced);
        verify(service).seedGlobalPolicy(broken);
    }

    @Test
    void readOnlyMode_seedsNothing() {
        readOnly.setEnabled(true);

        seeder.run(null);

        verifyNoInteractions(support, service);
    }
}
