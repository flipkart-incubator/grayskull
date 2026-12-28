package com.flipkart.grayskull.spi.models;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** A K8s Secret that carries a Grayskull secret, as seen by the admission webhook. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class K8sSecretRef {
    public static final String SOURCE_WEBHOOK = "webhook";

    /** The Grayskull secret's id. */
    private String secretRef;
    private String cluster;
    private String ns;
    /** K8s Secret name. */
    private String name;
    private int version;
    private Instant lastSeen;
    private String source;
}
