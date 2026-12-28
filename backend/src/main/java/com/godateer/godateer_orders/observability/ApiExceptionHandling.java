package com.godateer.godateer_orders.observability;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
class ApiExceptionHandling extends ResponseEntityExceptionHandler {
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception failure, Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        if (!status.is5xxServerError() || !(request instanceof ServletWebRequest servlet)) {
            return super.handleExceptionInternal(failure, body, headers, status, request);
        }
        UnexpectedFailures.log(servlet.getRequest(), failure);
        if (servlet.getResponse() != null && servlet.getResponse().isCommitted()) return null;
        return ResponseEntity.status(status).headers(headers).cacheControl(CacheControl.noStore())
                .body(problem(status));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(HttpServletRequest request, Exception failure) {
        if (failure instanceof AccessDeniedException denied) throw denied;
        if (failure instanceof AuthenticationException authentication) throw authentication;
        UnexpectedFailures.log(request, failure);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).cacheControl(CacheControl.noStore())
                .body(problem(HttpStatus.INTERNAL_SERVER_ERROR));
    }

    private ProblemDetail problem(HttpStatusCode status) {
        return ProblemDetail.forStatusAndDetail(status, "An unexpected error occurred.");
    }
}
