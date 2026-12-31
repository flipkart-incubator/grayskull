package com.flipkart.grayskull.audit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Gives every request an audit id in the MDC ({@link AuditIds#MDC_KEY}), before any other filter runs, and removes
 * it when the request is done. Audits created while handling the request take their ids from it ({@link AuditIds}).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AuditIdFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        MDC.put(AuditIds.MDC_KEY, UUID.randomUUID().toString());
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(AuditIds.MDC_KEY);
        }
    }
}
