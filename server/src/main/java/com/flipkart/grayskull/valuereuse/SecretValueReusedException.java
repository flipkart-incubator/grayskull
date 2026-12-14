package com.flipkart.grayskull.valuereuse;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Thrown when an upgrade value matches one of the last 3 versions. Does not say which one. */
public class SecretValueReusedException extends ResponseStatusException {
    public static final String ERROR_CODE = "SECRET_VALUE_REUSED";

    public SecretValueReusedException() {
        super(HttpStatus.BAD_REQUEST, "The new value matches a recent version of this secret. Use a new value.");
    }
}
