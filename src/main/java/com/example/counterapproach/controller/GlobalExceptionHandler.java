package com.example.counterapproach.controller;

import com.example.counterapproach.dto.ErrorResponse;
import com.example.counterapproach.exception.InvalidRequestException;
import com.example.counterapproach.exception.ShortCodeConflictException;
import com.example.counterapproach.exception.ShortCodeExpiredException;
import com.example.counterapproach.exception.ShortCodeNotFoundException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler({
            InvalidRequestException.class,
            MethodArgumentNotValidException.class,
            ConstraintViolationException.class
    })
    public ResponseEntity<ErrorResponse> handleBadRequest(Exception exception) {
        String message;
        if (exception instanceof MethodArgumentNotValidException methodArgumentNotValidException) {
            FieldError fieldError = methodArgumentNotValidException.getBindingResult().getFieldError();
            message = fieldError != null ? fieldError.getDefaultMessage() : "Invalid request";
        } else {
            message = exception.getMessage();
        }
        return ResponseEntity.badRequest().body(new ErrorResponse(message));
    }

    @ExceptionHandler(ShortCodeConflictException.class)
    public ResponseEntity<ErrorResponse> handleConflict(ShortCodeConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorResponse(exception.getMessage()));
    }

    @ExceptionHandler(ShortCodeNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(ShortCodeNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse(exception.getMessage()));
    }

    @ExceptionHandler(ShortCodeExpiredException.class)
    public ResponseEntity<ErrorResponse> handleGone(ShortCodeExpiredException exception) {
        return ResponseEntity.status(HttpStatus.GONE).body(new ErrorResponse(exception.getMessage()));
    }
}
