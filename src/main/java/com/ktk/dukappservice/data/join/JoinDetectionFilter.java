package com.ktk.dukappservice.data.join;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Looks for the month's winner right after every request that can have changed something: payments, activities, goals,
 * churches and birth dates all count, and they recalculate the round rows in many places, partly in parallel. After
 * the request everything is committed, and one request is one recalculation, however many people it touches.
 */
@Component
public class JoinDetectionFilter extends OncePerRequestFilter {
    private final JoinScheduler scheduler;

    public JoinDetectionFilter(JoinScheduler scheduler) {
        this.scheduler = scheduler;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String method = request.getMethod();
        return HttpMethod.GET.matches(method) || HttpMethod.HEAD.matches(method) || HttpMethod.OPTIONS.matches(method);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        } finally {
            scheduler.detectWinner();
        }
    }
}
