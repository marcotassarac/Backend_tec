package com.inventario.kafkaadmin.dto;

import jakarta.validation.constraints.NotEmpty;

import java.util.Map;

// Solo SET de configuraciones (por ejemplo retention.ms). Las claves que no existan las rechaza Kafka.
public record TopicConfigRequest(@NotEmpty Map<String, String> configs) {}
