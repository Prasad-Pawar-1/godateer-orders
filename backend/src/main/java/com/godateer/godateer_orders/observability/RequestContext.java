package com.godateer.godateer_orders.observability;

import java.util.Set;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.web.servlet.HandlerMapping;

public final class RequestContext {
    public static final String MDC_KEY = "requestId";
    private static final Set<String> METHODS = Set.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
    private static final Pattern ROUTE = Pattern.compile("/[a-zA-Z0-9_./{}*-]{0,159}");

    private RequestContext() {}

    static String method(HttpServletRequest request) {
        String method = request.getMethod();
        return method != null && METHODS.contains(method) ? method : "OTHER";
    }

    static String route(HttpServletRequest request) {
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (pattern != null) {
            String template = pattern.toString();
            if (ROUTE.matcher(template).matches()) return template;
        }
        return "(unmatched)";
    }

    static void set(String value) {
        if (value == null) MDC.remove(MDC_KEY);
        else MDC.put(MDC_KEY, value);
    }

    public static Runnable carry(Runnable operation) {
        String requestId = MDC.get(MDC_KEY);
        return () -> {
            String previous = MDC.get(MDC_KEY);
            set(requestId);
            try {
                operation.run();
            } finally {
                set(previous);
            }
        };
    }
}
