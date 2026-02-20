package com.example.counterapproach.exception;

public class ShortCodeExpiredException extends RuntimeException {

    public ShortCodeExpiredException(String message) {
        super(message);
    }
}
