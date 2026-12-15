package com.flipkart.grayskull.audit.mysql;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MaxExecutionTimeInspectorTest {

    private final MaxExecutionTimeInspector inspector = new MaxExecutionTimeInspector(5000);

    @Test
    void select_getsTheOptimizerHintRightAfterSelect() {
        assertThat(inspector.inspect("select r.id from audit_entry r where r.project_id=?"))
                .isEqualTo("select /*+ MAX_EXECUTION_TIME(5000) */ r.id from audit_entry r where r.project_id=?");
    }

    @Test
    void otherStatements_areLeftAlone() {
        String insert = "insert into audit_entry (audit_id) values (?)";
        assertThat(inspector.inspect(insert)).isEqualTo(insert);
    }
}
