package com.example.inventarymanagement.exception;

public class RagInitializationException extends RuntimeException {

    public RagInitializationException(String message) {
        super(message);
    }

    public RagInitializationException(String message, Throwable cause) {
        super(message, cause);
    }
}
