package com.godateer.godateer_orders.observability;

import java.util.Arrays;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class UnexpectedFailures {
    private static final Logger LOG = LoggerFactory.getLogger(UnexpectedFailures.class);

    private UnexpectedFailures() {}

    static void log(HttpServletRequest request, Throwable failure) {
        // SQL driver, SMTP and JSON exception messages can include personal data or credentials.
        var safeTrace = new RuntimeException(failure.getClass().getName());
        var frames = failure.getStackTrace();
        safeTrace.setStackTrace(frames.length > 32 ? Arrays.copyOf(frames, 32) : frames);
        LOG.error("request_failed method={} route={}", RequestContext.method(request), RequestContext.route(request), safeTrace);
    }
}
