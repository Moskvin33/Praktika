package org.example.exceptions;

public class BeanCreationException extends RuntimeException {
    public BeanCreationException(String message, Throwable cause) {
        super(message, cause);
    }
}