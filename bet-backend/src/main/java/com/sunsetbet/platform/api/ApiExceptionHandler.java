package com.sunsetbet.platform.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;

@RestControllerAdvice
public class ApiExceptionHandler {
    private final MessageSource messages;
    public ApiExceptionHandler(MessageSource messages) { this.messages = messages; }
    private String message(String key, String fallback) { return messages.getMessage(key, null, fallback, LocaleContextHolder.getLocale()); }
    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    ProblemDetail handleStatus(org.springframework.web.server.ResponseStatusException exception, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(exception.getStatusCode(), message("error.request", "Request could not be completed."));
        problem.setTitle(message("error.rejected.title", "Request rejected"));
        problem.setProperty("code", "REQUEST_REJECTED");
        addCorrelation(problem, request);
        return problem;
    }

    @ExceptionHandler(org.springframework.web.bind.MethodArgumentNotValidException.class)
    ProblemDetail handleValidation(org.springframework.web.bind.MethodArgumentNotValidException exception, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(org.springframework.http.HttpStatus.BAD_REQUEST, message("error.validation", "Request validation failed."));
        problem.setTitle(message("error.validation.title", "Invalid request"));
        problem.setProperty("code", "VALIDATION_ERROR");
        addCorrelation(problem, request);
        return problem;
    }

    @ExceptionHandler(org.springframework.dao.DuplicateKeyException.class)
    ProblemDetail handleDuplicate(org.springframework.dao.DuplicateKeyException exception, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, message("error.conflict", "The requested item conflicts with an existing record."));
        problem.setTitle(message("error.conflict.title", "Conflict"));
        problem.setProperty("code", "DUPLICATE_RESOURCE");
        addCorrelation(problem, request);
        return problem;
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception exception, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, message("error.internal", "An unexpected error occurred."));
        problem.setTitle(message("error.internal.title", "Internal server error"));
        problem.setProperty("code", "INTERNAL_ERROR");
        addCorrelation(problem, request);
        return problem;
    }

    private static void addCorrelation(ProblemDetail problem, HttpServletRequest request) {
        Object correlationId = request.getAttribute(RequestCorrelationFilter.REQUEST_ATTRIBUTE);
        if (correlationId instanceof String value) problem.setProperty("correlationId", value);
    }
}
