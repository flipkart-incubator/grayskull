package com.flipkart.grayskull.audit;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditIdFilterTest {

    private final AuditIdFilter filter = new AuditIdFilter();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void everyRequest_getsItsOwnAuditId_whileItRuns_andNoneAfterwards() throws ServletException, IOException {
        List<String> seen = new ArrayList<>();
        AtomicReference<String> currentSeenByAudits = new AtomicReference<>();

        for (int i = 0; i < 2; i++) {
            filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), new MockFilterChain() {
                @Override
                public void doFilter(jakarta.servlet.ServletRequest request, jakarta.servlet.ServletResponse response) {
                    seen.add(MDC.get(AuditIds.MDC_KEY));
                    currentSeenByAudits.set(AuditIds.current());
                }
            });
        }

        assertThat(seen).hasSize(2).doesNotContainNull().doesNotHaveDuplicates();
        seen.forEach(id -> assertThat(UUID.fromString(id)).isNotNull());
        assertThat(currentSeenByAudits.get()).isEqualTo(seen.get(1));
        assertThat(MDC.get(AuditIds.MDC_KEY)).isNull();
    }

    @Test
    void auditId_isRemovedEvenWhenTheRequestFails() {
        assertThatThrownBy(() -> filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest request, jakarta.servlet.ServletResponse response) {
                throw new IllegalStateException("handler failed");
            }
        })).isInstanceOf(IllegalStateException.class);

        assertThat(MDC.get(AuditIds.MDC_KEY)).isNull();
    }
}
