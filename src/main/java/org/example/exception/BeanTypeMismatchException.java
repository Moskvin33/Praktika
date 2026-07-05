package org.example.exceptions;

public class BeanTypeMismatchException extends RuntimeException {
    public BeanTypeMismatchException(String message) {
        super(message);
    }
}