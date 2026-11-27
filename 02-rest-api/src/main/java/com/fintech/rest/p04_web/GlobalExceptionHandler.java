package com.fintech.rest.p04_web;

import com.fintech.rest.p02_domain.BusinessRuleException;
import com.fintech.rest.p02_domain.PaymentNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * RFC 7807 "Problem Details" for every error.
 *
 * <p>Extends {@link ResponseEntityExceptionHandler} so Boot's own {@code ProblemDetailsExceptionHandler} backs off
 * ({@code @ConditionalOnMissingBean(ResponseEntityExceptionHandler.class)}) and framework exceptions (405, 415,
 * missing header, type mismatch...) still produce {@code application/problem+json}. If you instead register a plain
 * {@code @ControllerAdvice}, Boot's handler (order 0) wins for the exceptions it covers and you get
 * {@code type: about:blank}.</p>
 *
 * <ul>
 *   <li>Stable, documented {@code type} URIs: clients switch on them, not on human text.</li>
 *   <li>Validation errors list every failing field at once (one round-trip for the client).</li>
 *   <li>500s never leak internals: a correlation id is returned and the stack trace goes to the log only.</li>
 * </ul>
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final String BASE = "https://api.fintech.example/problems/";

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            errors.merge(fe.getField(), fe.getDefaultMessage(), (a, b) -> a + "; " + b);
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(validationProblem(errors, path(request)));
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        ProblemDetail pd = base(HttpStatus.BAD_REQUEST, "malformed-request",
                "Request body is malformed or has wrong types", path(request));
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(pd);
    }

    /**
     * Constraints on {@code @RequestHeader}/{@code @PathVariable}/{@code @RequestParam} are checked by method
     * validation, not by body binding. With {@code @Validated} on the controller the AOP proxy throws
     * {@link ConstraintViolationException}; without it Spring 6.1+ throws {@link HandlerMethodValidationException}.
     * Both are client errors and must map to the same 400 as body validation, never to the 500 catch-all.
     */
    @ExceptionHandler(ConstraintViolationException.class)
    ProblemDetail onConstraintViolation(ConstraintViolationException ex, HttpServletRequest req) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (ConstraintViolation<?> v : ex.getConstraintViolations()) {
            String field = null;
            for (Path.Node node : v.getPropertyPath()) field = node.getName();   // "create.idempotencyKey" -> "idempotencyKey"
            errors.merge(field, v.getMessage(), (a, b) -> a + "; " + b);
        }
        return validationProblem(errors, req.getRequestURI());
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex, HttpHeaders headers,
                                                                            HttpStatusCode status, WebRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (ParameterValidationResult r : ex.getAllValidationResults()) {
            String field = r.getMethodParameter().getParameterName();
            r.getResolvableErrors().forEach(e -> errors.merge(field, e.getDefaultMessage(), (a, b) -> a + "; " + b));
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(validationProblem(errors, path(request)));
    }

    private ProblemDetail validationProblem(Map<String, String> errors, String instance) {
        ProblemDetail pd = base(HttpStatus.BAD_REQUEST, "validation-error", "Request validation failed", instance);
        pd.setProperty("errors", errors);
        return pd;
    }

    @ExceptionHandler(PaymentNotFoundException.class)
    ProblemDetail onNotFound(PaymentNotFoundException ex, HttpServletRequest req) {
        ProblemDetail pd = base(HttpStatus.NOT_FOUND, "payment-not-found", ex.getMessage(), req.getRequestURI());
        pd.setProperty("paymentId", ex.getId());
        return pd;
    }

    @ExceptionHandler(BusinessRuleException.class)
    ProblemDetail onBusinessRule(BusinessRuleException ex, HttpServletRequest req) {
        ProblemDetail pd = base(HttpStatus.UNPROCESSABLE_ENTITY, "business-rule-violation", ex.getMessage(), req.getRequestURI());
        pd.setProperty("code", ex.getCode());
        return pd;
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail onUnexpected(Exception ex, HttpServletRequest req) {
        String correlationId = MDC.get("correlationId") != null ? MDC.get("correlationId") : UUID.randomUUID().toString();
        log.error("Unhandled exception correlationId={} path={}", correlationId, req.getRequestURI(), ex);
        ProblemDetail pd = base(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error",
                "An unexpected error occurred. Quote the correlationId when contacting support.", req.getRequestURI());
        pd.setProperty("correlationId", correlationId);
        return pd;
    }

    private static String path(WebRequest request) {
        return ((ServletWebRequest) request).getRequest().getRequestURI();
    }

    private ProblemDetail base(HttpStatus status, String type, String detail, String instance) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setType(URI.create(BASE + type));
        pd.setTitle(status.getReasonPhrase());
        pd.setInstance(URI.create(instance));
        pd.setProperty("timestamp", Instant.now());
        return pd;
    }
}
