package com.flipkart.grayskull.exception;

import com.flipkart.grayskull.models.dto.response.ResponseTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GlobalExceptionHandlerErrorCodeTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void errorCodeException_usesItsOwnCode() {
        ResponseEntity<ResponseTemplate<Void>> response = handler.handleResponseStatusException(
                ErrorCodeException.invalidState("already disabled"), null);
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("INVALID_STATE", response.getBody().getCode());
    }

    @Test
    void statusException_usesStatusNameOrNumber() {
        assertEquals("NOT_FOUND", handler.handleResponseStatusException(new NotFoundException("x"), null).getBody().getCode());
        assertEquals("499", handler.handleResponseStatusException(
                new ResponseStatusException(HttpStatusCode.valueOf(499)), null).getBody().getCode());
    }
}
