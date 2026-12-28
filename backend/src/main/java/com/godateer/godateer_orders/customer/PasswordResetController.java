package com.godateer.godateer_orders.customer;

import java.time.Duration;
import java.util.concurrent.Semaphore;
import com.godateer.godateer_orders.observability.RequestContext;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.CacheControl;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PasswordResetController {
    private static final Logger LOG = LoggerFactory.getLogger(PasswordResetController.class);
    private final Validator validator;
    private final PasswordResetService reset;
    private final TaskExecutor executor;
    private final Semaphore outstanding = new Semaphore(8);
    private long window = System.nanoTime();
    private int submitted;

    PasswordResetController(Validator validator, PasswordResetService reset, @Qualifier("applicationTaskExecutor") TaskExecutor executor) {
        this.validator = validator;
        this.reset = reset;
        this.executor = executor;
    }

    @PostMapping("/api/auth/forgot-password")
    ResponseEntity<?> request(@RequestBody Request body) {
        String email = CustomerRegistrationService.normalizedEmail(body.email(), validator);
        if (email == null) return invalid("Enter a valid email address.");
        if (!admit()) {
            LOG.debug("password_reset_skipped reason=request_limit");
        } else if (!outstanding.tryAcquire()) {
            LOG.debug("password_reset_skipped reason=worker_capacity");
        } else {
            try {
                executor.execute(RequestContext.carry(() -> {
                    try {
                        reset.issue(email);
                    } catch (RuntimeException failure) {
                        LOG.warn("password_reset_processing_failed exception_type={}", failure.getClass().getSimpleName());
                    } finally {
                        outstanding.release();
                    }
                }));
            } catch (RuntimeException failure) {
                outstanding.release();
                LOG.warn("password_reset_scheduling_failed exception_type={}", failure.getClass().getSimpleName());
            }
        }
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .body(new Notice("If password reset can proceed, check your email for a reset link."));
    }

    @PostMapping("/api/auth/reset-password")
    ResponseEntity<?> complete(@RequestBody Complete body) {
        if (!CustomerRegistrationService.validPassword(body.newPassword())) return invalid("Use 15–128 characters for the new password.");
        return reset.reset(body.token(), body.newPassword())
                ? ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build()
                : invalid("This reset link is invalid or expired. Request a new link.");
    }

    private synchronized boolean admit() {
        long now = System.nanoTime();
        if (now - window >= Duration.ofMinutes(1).toNanos()) {
            window = now;
            submitted = 0;
        }
        if (submitted >= 60) return false;
        submitted++;
        return true;
    }

    private ResponseEntity<ProblemDetail> invalid(String detail) {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                .body(ProblemDetail.forStatusAndDetail(org.springframework.http.HttpStatus.BAD_REQUEST, detail));
    }

    record Notice(String message) {}
    record Request(String email) { @Override public String toString() { return "Request[redacted]"; } }
    record Complete(String token, String newPassword) { @Override public String toString() { return "Complete[redacted]"; } }
}
