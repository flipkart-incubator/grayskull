package com.flipkart.grayskull.audit;

/**
 * Defines the types of actions that can be audited within the system.
 */
public enum AuditAction {
    /**
     * Represents the creation of a new secret.
     */
    CREATE_SECRET,
    /**
     * Represent the action of reading private part of a secret
     */
    READ_SECRET,
    /**
     * Represent the action of reading private part of specific version of a secret
     */
    READ_SECRET_VERSION,
    /**
     * Represents the update (upgrade) of an existing secret's data, creating a new
     * version.
     */
    UPGRADE_SECRET_DATA,
    /**
     * Represents the deletion of a secret.
     */
    DELETE_SECRET,

    /**
     * Represents the hard deletion of a secret.
     */
    DESTROY_SECRET,

    /**
     * Represents a secret value read via the batch endpoint.
     */
    BATCH_GET_SECRETS,

    /** Rotation policy created. */
    CREATE_ROTATION_POLICY,

    /** Rotation policy updated. */
    UPDATE_ROTATION_POLICY,

    /** Rotation policy soft-deleted (DISABLED). */
    DELETE_ROTATION_POLICY,

    /** Rotation policy hard-deleted. */
    DESTROY_ROTATION_POLICY,
}
