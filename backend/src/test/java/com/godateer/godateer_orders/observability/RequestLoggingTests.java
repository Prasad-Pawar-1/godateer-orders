package com.godateer.godateer_orders.observability;

import java.time.Duration;
import java.util.UUID;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RequestLoggingTests {
    private static final String ID = "bc6ef81b-acab-408f-928d-324737214264";
    private static final String SECRET = "private-value@example.test";
    private static final String HEADER = "X-Request-ID";
    private final Logger filterLogger = (Logger) LoggerFactory.getLogger(RequestLoggingFilter.class);
    private final Logger failureLogger = (Logger) LoggerFactory.getLogger(UnexpectedFailures.class);
    private final ListAppender<ILoggingEvent> events = new ListAppender<>() {
        @Override public void append(ILoggingEvent event) {
            event.prepareForDeferredProcessing();
            super.append(event);
        }
    };

    @BeforeEach
    void attach() {
        events.start();
        filterLogger.addAppender(events);
        failureLogger.addAppender(events);
    }

    @AfterEach
    void detach() {
        filterLogger.detachAppender(events);
        failureLogger.detachAppender(events);
        events.stop();
        MDC.remove(RequestContext.MDC_KEY);
    }

    @Test
    void validIdReachesHandlerAndRouteTemplateKeepsRequestDataOutOfLogs() throws Exception {
        var mvc = mvc(Duration.ZERO);
        mvc.perform(get("/test/orders/{id}?email={email}", SECRET, SECRET)
                        .header(HEADER, ID).header("Authorization", "Bearer synthetic-token"))
                .andExpect(status().isOk()).andExpect(header().string(HEADER, ID)).andExpect(content().string(ID));

        assertThat(events.list).singleElement().satisfies(event -> {
            assertThat(event.getMDCPropertyMap()).containsEntry(RequestContext.MDC_KEY, ID);
            assertThat(event.getFormattedMessage()).contains("method=GET route=/test/orders/{id} status=200 duration_ms=")
                    .doesNotContain(SECRET, "synthetic-token");
        });
        assertThat(MDC.get(RequestContext.MDC_KEY)).isNull();
    }

    @Test
    void unsafeOrMultipleIdsAreReplacedAndUnmatchedRequestsLogNoRawPath() throws Exception {
        var mvc = mvc(Duration.ZERO);
        var unknown = mvc.perform(get("/missing/{id}", SECRET).header(HEADER, SECRET))
                .andExpect(status().isNotFound()).andReturn();
        String generated = unknown.getResponse().getHeader(HEADER);
        assertThat(UUID.fromString(generated)).isNotNull();

        String duplicate = mvc.perform(get("/test/orders/1").header(HEADER, ID, ID))
                .andExpect(status().isOk()).andReturn().getResponse().getHeader(HEADER);
        assertThat(UUID.fromString(duplicate)).isNotNull();
        assertThat(duplicate).isNotEqualTo(ID);
        assertThat(events.list.getFirst().getFormattedMessage()).contains("route=(unmatched) status=404")
                .doesNotContain(SECRET);
        assertThat(events.list).allMatch(event -> event.getThrowableProxy() == null);
        assertThat(MDC.get(RequestContext.MDC_KEY)).isNull();
    }

    @Test
    void unexpectedFailureHasOneSafeStackAndOneSlowSummary() throws Exception {
        mvc(Duration.ofNanos(1)).perform(get("/test/failure").header(HEADER, ID))
                .andExpect(status().isInternalServerError()).andExpect(header().string(HEADER, ID))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."));
        assertThat(events.list).hasSize(2);
        var failure = events.list.getFirst();
        assertThat(failure.getLevel()).isEqualTo(Level.ERROR);
        assertThat(failure.getThrowableProxy().getMessage()).isEqualTo(IllegalStateException.class.getName());
        assertThat(failure.getThrowableProxy().getStackTraceElementProxyArray()).isNotEmpty();
        assertThat(failure.getThrowableProxy().getStackTraceElementProxyArray().length).isLessThanOrEqualTo(32);
        assertThat(failure.getThrowableProxy().getCause()).isNull();
        assertThat(events.list.getLast().getLevel()).isEqualTo(Level.WARN);
        assertThat(events.list.getLast().getFormattedMessage()).contains("request_slow", "route=/test/failure", "status=500");
        assertThat(MDC.get(RequestContext.MDC_KEY)).isNull();
    }

    @Test
    void frameworkServerErrorAlsoHidesItsReason() throws Exception {
        mvc(Duration.ZERO).perform(get("/test/unavailable"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred."));
        assertThat(events.list).filteredOn(event -> event.getThrowableProxy() != null).singleElement()
                .satisfies(event -> assertThat(event.getThrowableProxy().getMessage()).doesNotContain(SECRET));
    }

    @Test
    void carriedContextRestoresWorkerStateAfterFailure() {
        MDC.put(RequestContext.MDC_KEY, ID);
        Runnable captured = RequestContext.carry(() -> {
            assertThat(MDC.get(RequestContext.MDC_KEY)).isEqualTo(ID);
            throw new IllegalStateException();
        });
        MDC.put(RequestContext.MDC_KEY, "previous");
        org.assertj.core.api.Assertions.assertThatThrownBy(captured::run).isInstanceOf(IllegalStateException.class);
        assertThat(MDC.get(RequestContext.MDC_KEY)).isEqualTo("previous");
    }

    private MockMvc mvc(Duration slow) {
        return MockMvcBuilders.standaloneSetup(new Fixture()).setControllerAdvice(new ApiExceptionHandling())
                .addFilters(new RequestLoggingFilter(slow)).build();
    }

    @RestController
    static class Fixture {
        @GetMapping("/test/orders/{id}")
        String requestId() { return MDC.get(RequestContext.MDC_KEY); }

        @GetMapping("/test/failure")
        String failure() { throw new IllegalStateException(SECRET, new IllegalArgumentException("other secret")); }

        @GetMapping("/test/unavailable")
        String unavailable() { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, SECRET); }
    }
}
