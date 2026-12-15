package com.flipkart.grayskull.audit.mysql;

import org.hibernate.resource.jdbc.spi.StatementInspector;

/**
 * Adds MySQL's {@code /*+ MAX_EXECUTION_TIME(n) *}{@code /} optimizer hint to every SELECT, so MySQL stops a slow audit
 * query itself instead of leaving it running after the client gave up. Hibernate's own query hints cannot do this:
 * for MySQL it renders them as an index hint ({@code use index (...)}), not as an optimizer hint.
 */
class MaxExecutionTimeInspector implements StatementInspector {

    private static final String SELECT = "select ";

    private final String hintedSelect;

    MaxExecutionTimeInspector(int timeoutMs) {
        this.hintedSelect = "select /*+ MAX_EXECUTION_TIME(" + timeoutMs + ") */ ";
    }

    @Override
    public String inspect(String sql) {
        return sql.startsWith(SELECT) ? hintedSelect + sql.substring(SELECT.length()) : sql;
    }
}
