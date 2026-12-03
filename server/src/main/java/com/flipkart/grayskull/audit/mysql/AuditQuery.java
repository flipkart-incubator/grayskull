package com.flipkart.grayskull.audit.mysql;

import java.time.Instant;

/**
 * Filters of an audit query. Every field is optional (null means "no filter").
 *
 * @param projectId    project the audited resource belongs to
 * @param resourceName name of the audited resource, e.g. the secret name
 * @param resourceType type of the audited resource, e.g. "SECRET"
 * @param action       audit action name, e.g. "READ_SECRET"
 * @param userType     "SERVICE" or "HUMAN"
 * @param after        exclusive lower bound on the event timestamp
 */
public record AuditQuery(String projectId, String resourceName, String resourceType, String action,
                         String userType, Instant after) {
}
