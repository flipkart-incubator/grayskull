package com.flipkart.grayskull.audit.mysql;

import com.flipkart.grayskull.audit.mysql.entity.AuditEntryRow;
import lombok.experimental.UtilityClass;
import org.springframework.data.jpa.domain.Specification;

/**
 * Query building blocks for {@link AuditEntryRow}. Only filters that are present become predicates, so MySQL can use
 * the index matching the filters given (every index ends in {@code ts, id}).
 */
@UtilityClass
public class AuditRowSpecifications {

    public static final String TS = "ts";
    public static final String ROW_ID = "rowId";

    /** The user type filter is SERVICE or HUMAN (the API's {@code UserType}); rows store SERVICE, HUMAN or OTHER. */
    public static Specification<AuditEntryRow> matching(AuditQuery query) {
        return Specification.allOf(
                equalIfPresent("projectId", query.projectId()),
                equalIfPresent("resourceName", query.resourceName()),
                equalIfPresent("resourceType", query.resourceType()),
                equalIfPresent("action", query.action()),
                equalIfPresent("userType", query.userType()),
                query.after() == null ? null : (root, q, cb) -> cb.greaterThan(root.get(TS), query.after())
        );
    }

    private static Specification<AuditEntryRow> equalIfPresent(String field, Object value) {
        return value == null ? null : (root, q, cb) -> cb.equal(root.get(field), value);
    }
}
