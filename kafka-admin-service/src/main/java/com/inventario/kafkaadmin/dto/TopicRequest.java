package com.inventario.kafkaadmin.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.util.Map;

public record TopicRequest(
        @NotBlank
        @Pattern(regexp = "[a-zA-Z0-9._-]{1,249}", message = "nombre de topico invalido")
        String nombre,

        @Min(1) int particiones,

        @Min(1) short replicationFactor,

        Map<String, String> configs
) {
    public TopicRequest {
        if (configs == null) configs = Map.of();
    }
}
