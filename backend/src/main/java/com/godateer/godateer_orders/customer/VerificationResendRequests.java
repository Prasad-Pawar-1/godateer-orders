package com.godateer.godateer_orders.customer;

import java.time.Duration;
import java.util.concurrent.Semaphore;
import com.godateer.godateer_orders.observability.RequestContext;

import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;

@Service
class VerificationResendRequests {
    private static final Logger LOGGER = LoggerFactory.getLogger(VerificationResendRequests.class);
    private static final int REQUESTS_PER_MINUTE = 60;
    private static final long WINDOW_NANOS = Duration.ofMinutes(1).toNanos();

    private final Validator validator;
    private final EmailVerificationService verification;
    private final TaskExecutor executor;
    private final Semaphore outstanding = new Semaphore(8);
    private long windowStarted = System.nanoTime();
    private int requestsInWindow;

    VerificationResendRequests(Validator validator, EmailVerificationService verification,
            @Qualifier("applicationTaskExecutor") TaskExecutor executor) {
        this.validator = validator;
        this.verification = verification;
        this.executor = executor;
    }

    boolean accept(String email) {
        String normalized = CustomerRegistrationService.normalizedEmail(email, validator);
        if (normalized == null) {
            return false;
        }
        // Admission and the response depend only on request volume and syntax.
        if (!allowRequest() || !outstanding.tryAcquire()) {
            return true;
        }
        try {
            executor.execute(RequestContext.carry(() -> {
                try {
                    verification.resend(normalized);
                } catch (RuntimeException failure) {
                    LOGGER.warn("Verification resend could not be processed");
                } finally {
                    outstanding.release();
                }
            }));
        } catch (RuntimeException failure) {
            outstanding.release();
            LOGGER.warn("Verification resend could not be scheduled");
        }
        return true;
    }

    private synchronized boolean allowRequest() {
        long now = System.nanoTime();
        if (now - windowStarted >= WINDOW_NANOS) {
            windowStarted = now;
            requestsInWindow = 0;
        }
        if (requestsInWindow == REQUESTS_PER_MINUTE) {
            return false;
        }
        requestsInWindow++;
        return true;
    }
}
