package com.fixhere.config;

import org.springframework.http.HttpStatus;

/** Business error mapped to application/problem+json with a stable code. */
public class ApiProblemException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public ApiProblemException(HttpStatus status, String code, String detail) {
        super(detail);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
}
