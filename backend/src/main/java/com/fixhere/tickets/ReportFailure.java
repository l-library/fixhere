package com.fixhere.tickets;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;

final class ReportFailure extends ErrorResponseException {
    ReportFailure(HttpStatus status, String code) {
        super(status);
        getBody().setProperty("code", code);
    }

    static ReportFailure invalid(String field) {
        var error = new ReportFailure(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED");
        error.getBody().setProperty("errors", List.of(Map.of(
                "field", field, "code", "INVALID", "message", "Select or enter a valid value.")));
        return error;
    }

    static ReportFailure missing() {
        return new ReportFailure(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND");
    }
}
