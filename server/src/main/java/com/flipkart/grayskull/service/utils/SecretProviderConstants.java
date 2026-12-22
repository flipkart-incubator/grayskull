package com.flipkart.grayskull.service.utils;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;

import java.util.Set;

@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class SecretProviderConstants {
    public static final String PROVIDER_SELF = "SELF";

    public static final String REVOKE_URL_KEY = "revokeUrl";
    public static final String ROTATE_URL_KEY = "rotateUrl";

    /** providerMeta key holding the secret type. */
    public static final String TYPE_KEY = "type";
    /** Secret types whose data must carry a non-blank public part. */
    public static final Set<String> PUBLIC_PART_REQUIRED_TYPES =
            Set.of("KEY_PAIR", "AUTHN_CLIENT_CREDENTIALS", "DB_CREDENTIALS");
}
