package com.inventario.kafkaadmin.controller;

import org.apache.kafka.common.errors.TopicExistsException;
import org.apache.kafka.common.errors.UnknownTopicOrPartitionException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    // Las llamadas de AdminClient devuelven ExecutionException: el error real viene en la causa
    @ExceptionHandler(ExecutionException.class)
    public ResponseEntity<Map<String, String>> kafkaError(ExecutionException ex) {
        Throwable causa = ex.getCause() != null ? ex.getCause() : ex;
        HttpStatus status;
        if (causa instanceof UnknownTopicOrPartitionException) status = HttpStatus.NOT_FOUND;
        else if (causa instanceof TopicExistsException) status = HttpStatus.CONFLICT;
        else status = HttpStatus.BAD_REQUEST;
        return ResponseEntity.status(status).body(Map.of("error", String.valueOf(causa.getMessage())));
    }

    @ExceptionHandler(TimeoutException.class)
    public ResponseEntity<Map<String, String>> timeout(TimeoutException ex) {
        return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT)
                .body(Map.of("error", "Kafka no respondio a tiempo; revisa que los brokers esten arriba"));
    }
}
