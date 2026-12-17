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
     * Represents rolling a secret back to an existing, older data version.
     */
    ROLLBACK_SECRET_DATA,
    /**
     * Represents the deletion of a secret.
     */
    DELETE_SECRET,

    /**
     * Represents reactivating a soft-deleted secret.
     */
    REACTIVATE_SECRET,

    /**
     * Represents the hard deletion of a secret.
     */
    DESTROY_SECRET,

    /**
     * Represents a secret value read via the batch endpoint.
     */
    BATCH_GET_SECRETS,

    /**
     * Represents an update of a secret's provider metadata.
     */
    UPDATE_METADATA,
}
