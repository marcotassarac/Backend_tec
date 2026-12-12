package com.inventario.report.config;

import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Configuracion de Azure Event Hubs (protocolo Kafka). Solo se usa con el perfil "eventhubs";
 * con RabbitMQ (perfil por defecto) estos beans existen pero nunca se conectan.
 */
@Configuration
public class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    /** Event hub con los eventos de producto (reemplaza a cola.notificaciones y cola.auditoria). */
    public static final String EVENT_HUB_PRODUCTOS = "producto-eventos";
    /** Event hub de mensajes fallidos (reemplaza a cola.notificaciones.dlq y cola.auditoria.dlq). */
    public static final String EVENT_HUB_DLQ = "producto-eventos-dlq";

    /**
     * Reemplazo de la DLQ de RabbitMQ: Event Hubs no tiene DLQ propia, asi que se arma en el codigo.
     * - IllegalArgumentException (evento invalido): va directo a producto-eventos-dlq, sin reintentos,
     *   igual que default-requeue-rejected=false en RabbitMQ.
     * - Cualquier otro error: se reintenta 2 veces (1 s de espera) y luego va a la DLQ.
     * Sin esto, Spring Kafka reintentaria 10 veces y despues descartaria el evento.
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaOperations<Object, Object> kafkaTemplate) {
        DeadLetterPublishingRecoverer haciaDlq = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (registro, ex) -> {
                    log.warn("Evento de {} (particion {}, offset {}) enviado a {}",
                            registro.topic(), registro.partition(), registro.offset(), EVENT_HUB_DLQ);
                    return new TopicPartition(EVENT_HUB_DLQ, -1);
                });
        DefaultErrorHandler handler = new DefaultErrorHandler(haciaDlq, new FixedBackOff(1000L, 2));
        handler.addNotRetryableExceptions(IllegalArgumentException.class);
        return handler;
    }
}
