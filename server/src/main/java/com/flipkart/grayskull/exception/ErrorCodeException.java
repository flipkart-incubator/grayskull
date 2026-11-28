package com.flipkart.grayskull.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * A {@link ResponseStatusException} that carries its own error code (e.g. INVALID_VALUE) instead of the HTTP status
 * name. {@link GlobalExceptionHandler} puts the code in the response.
 */
@Getter
public class ErrorCodeException extends ResponseStatusException {

    public static final String INVALID_VALUE = "INVALID_VALUE";
    public static final String OUT_OF_LIMIT = "OUT_OF_LIMIT";
    public static final String INVALID_STATE = "INVALID_STATE";

    private final String errorCode;

    public ErrorCodeException(HttpStatus status, String errorCode, String reason) {
        super(status, reason);
        this.errorCode = errorCode;
    }

    public static ErrorCodeException invalidValue(String reason) {
        return new ErrorCodeException(HttpStatus.BAD_REQUEST, INVALID_VALUE, reason);
    }

    public static ErrorCodeException outOfLimit(String reason) {
        return new ErrorCodeException(HttpStatus.BAD_REQUEST, OUT_OF_LIMIT, reason);
    }

    public static ErrorCodeException invalidState(String reason) {
        return new ErrorCodeException(HttpStatus.BAD_REQUEST, INVALID_STATE, reason);
    }
}
