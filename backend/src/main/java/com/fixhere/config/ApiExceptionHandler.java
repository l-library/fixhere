package com.fixhere.config;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = body instanceof ProblemDetail existing ? existing
                : exception instanceof ErrorResponseException error ? error.getBody() : ProblemDetail.forStatus(status);
        if (exception instanceof MethodArgumentNotValidException invalid) {
            problem.setProperty("code", "VALIDATION_FAILED");
            problem.setProperty("errors", invalid.getFieldErrors().stream().map(field -> Map.of(
                    "field", field.getField(), "code", String.valueOf(field.getCode()),
                    "message", "Check the required value and its length.")).toList());
        } else if (exception instanceof HttpMessageNotReadableException || exception instanceof TypeMismatchException) {
            problem.setProperty("code", "VALIDATION_FAILED");
        } else if (problem.getProperties() == null || !problem.getProperties().containsKey("code")) {
            problem.setProperty("code", "HTTP_" + status.value());
        }
        return super.handleExceptionInternal(exception, problem, headers, status, request);
    }

    @ExceptionHandler(org.springframework.security.core.AuthenticationException.class)
    ProblemDetail handleAuthentication(org.springframework.security.core.AuthenticationException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED,
                "Invalid username or password.");
        problem.setProperty("code", "AUTHENTICATION_REQUIRED");
        return problem;
    }

    @ExceptionHandler(ApiProblemException.class)
    ProblemDetail handleApiProblem(ApiProblemException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(exception.status(), exception.getMessage());
        problem.setProperty("code", exception.code());
        return problem;
    }

    @ExceptionHandler({org.springframework.dao.PessimisticLockingFailureException.class,
            jakarta.persistence.PessimisticLockException.class, jakarta.persistence.LockTimeoutException.class})
    ProblemDetail handleLockConflict(Exception exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Another operation is holding the required locks. Refresh before retrying.");
        problem.setProperty("code", "TICKET_LOCK_CONFLICT");
        return problem;
    }

    @ExceptionHandler({org.springframework.dao.OptimisticLockingFailureException.class,
            jakarta.persistence.OptimisticLockException.class})
    ProblemDetail handleVersionConflict(Exception exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "The ticket changed. Refresh before retrying.");
        problem.setProperty("code", "STALE_TICKET_VERSION");
        return problem;
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpectedException(Exception exception) {
        LOG.error("Unhandled request failure of type {}", exception.getClass().getName());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred.");
        problem.setProperty("code", "INTERNAL_ERROR");
        return problem;
    }
}
