package com.flipkart.grayskull.audit;

import lombok.experimental.UtilityClass;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Audit ids, taken from the request's {@link #MDC_KEY} (set by {@link AuditIdFilter}).
 * <p>
 * An audit gets its id once, where it is created, and keeps it in the outbox or Derby through every retry; the audit
 * store uses it as the row id, so a re-sent copy is detected as a duplicate.
 */
@UtilityClass
public class AuditIds {

    /** MDC key of the request's audit id; it also appears in the request's log lines. */
    public static final String MDC_KEY = "auditId";

    /** Id of the request's audit: the request's audit id, or a random id outside a request. */
    public static String current() {
        String requestAuditId = MDC.get(MDC_KEY);
        return requestAuditId != null ? requestAuditId : UUID.randomUUID().toString();
    }

    /**
     * Id of the audit of one secret in a request that audits several (batch reads): derived from the request's audit
     * id, the project and the secret name. A batch never repeats a secret (it is rejected), so the ids are distinct.
     */
    public static String forSecret(String projectId, String secretName) {
        // the project id's length makes the join unambiguous: different (project, secret) pairs never give the same key
        String key = current() + ':' + projectId.length() + ':' + projectId + secretName;
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
    }
}
