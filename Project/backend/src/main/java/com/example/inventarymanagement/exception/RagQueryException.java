package com.example.inventarymanagement.exception;

public class RagQueryException extends RuntimeException {

    public RagQueryException(String message) {
        super(message);
    }

    public RagQueryException(String message, Throwable cause) {
        super(message, cause);
    }
}
