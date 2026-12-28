package com.godateer.godateer_orders.observability;

import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class RequestLoggingFilter extends OncePerRequestFilter {
    private static final String HEADER = "X-Request-ID";
    private static final Logger LOG = LoggerFactory.getLogger(RequestLoggingFilter.class);
    private static final Pattern ID = Pattern.compile("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");
    private final long slowNanos;

    RequestLoggingFilter(@Value("${app.observability.slow-request-threshold}") Duration slowThreshold) {
        if (slowThreshold.isNegative()) throw new IllegalArgumentException("Slow request threshold cannot be negative");
        this.slowNanos = slowThreshold.toNanos();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var headers = request.getHeaders(HEADER);
        String supplied = headers.hasMoreElements() ? headers.nextElement() : "";
        String requestId = !headers.hasMoreElements() && ID.matcher(supplied).matches()
                ? supplied : UUID.randomUUID().toString();
        String previous = MDC.get(RequestContext.MDC_KEY);
        RequestContext.set(requestId);
        long start = System.nanoTime();
        response.setHeader(HEADER, requestId);
        int status = HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
        try {
            chain.doFilter(request, response);
            status = response.getStatus();
        } catch (IOException | ServletException | RuntimeException failure) {
            UnexpectedFailures.log(request, failure);
            if (response.isCommitted()) {
                status = response.getStatus();
                // The response cannot be replaced. Give the container a safe exception to abort the exchange.
                throw new ServletException("Response processing failed");
            }
            response.resetBuffer();
            response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        } finally {
            long duration = System.nanoTime() - start;
            try {
                if (slowNanos > 0 && duration >= slowNanos) {
                    LOG.warn("request_slow method={} route={} status={} duration_ms={}",
                            RequestContext.method(request), RequestContext.route(request), status, TimeUnit.NANOSECONDS.toMillis(duration));
                } else {
                    LOG.info("request method={} route={} status={} duration_ms={}",
                            RequestContext.method(request), RequestContext.route(request), status, TimeUnit.NANOSECONDS.toMillis(duration));
                }
            } finally {
                RequestContext.set(previous);
            }
        }
    }
}
