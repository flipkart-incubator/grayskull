package com.flipkart.grayskull.audit;

import com.flipkart.grayskull.audit.utils.RequestUtils;
import com.flipkart.grayskull.spi.AsyncAuditLogger;
import com.flipkart.grayskull.spi.authn.GrayskullAuthentication;
import com.flipkart.grayskull.spi.models.AuditEntry;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * Creates and queues the audit of a read of a secret's data (single read, version read, batch read). Write audits
 * are recorded by {@link AuditAspect} instead, in the transaction of the write.
 */
@Component
@RequiredArgsConstructor
public class ReadAuditLogger {

    private final AsyncAuditLogger asyncAuditLogger;
    private final RequestUtils requestUtils;

    /**
     * @param auditId id of this audit (see {@link AuditIds}); a retry of the same audit must send the same id
     */
    public void log(String auditId, AuditAction action, String projectId, String secretName, Integer dataVersion, String publicPart) {
        GrayskullAuthentication authentication = (GrayskullAuthentication) SecurityContextHolder.getContext().getAuthentication();
        Map<String, String> metadata = new HashMap<>(requestUtils.getAdditionalMetadata());
        metadata.put("publicPart", publicPart);
        asyncAuditLogger.log(AuditEntry.builder()
                .id(auditId)
                .projectId(projectId)
                .resourceType(AuditConstants.RESOURCE_TYPE_SECRET)
                .resourceName(secretName)
                .resourceVersion(dataVersion)
                .action(action.name())
                .userId(authentication.getName())
                .actorId(authentication.getActor())
                .ips(requestUtils.getRemoteIPs())
                .metadata(metadata)
                .build());
    }
}
