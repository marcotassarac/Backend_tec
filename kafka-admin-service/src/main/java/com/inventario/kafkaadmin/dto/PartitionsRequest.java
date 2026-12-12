package com.inventario.kafkaadmin.dto;

import jakarta.validation.constraints.Min;

// Kafka solo permite AUMENTAR particiones, nunca reducirlas.
public record PartitionsRequest(@Min(1) int total) {}
