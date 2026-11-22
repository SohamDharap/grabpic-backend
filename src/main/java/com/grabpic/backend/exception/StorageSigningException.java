package com.grabpic.backend.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
public class StorageSigningException extends RuntimeException {
    public StorageSigningException(String message) {
        super(message);
    }

    public StorageSigningException(String message, Throwable cause) {
        super(message, cause);
    }
}
