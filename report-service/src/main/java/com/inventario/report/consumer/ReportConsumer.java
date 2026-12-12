package com.inventario.report.consumer;

import com.inventario.report.config.KafkaConfig;
import com.inventario.report.config.RabbitMQConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class ReportConsumer {

    private static final Logger log = LoggerFactory.getLogger(ReportConsumer.class);

    /** Nombres que aparecen en los logs segun el broker activo (RabbitMQ o Azure Event Hubs). */
    private final String origen;
    private final String destinoDlq;

    public ReportConsumer(@Value("${app.mensajeria.eventhubs-activo:false}") boolean eventHubsActivo) {
        this.origen = eventHubsActivo
                ? KafkaConfig.EVENT_HUB_PRODUCTOS + " (Azure Event Hubs, grupo kardex)" : RabbitMQConfig.COLA_NOTIFICACIONES;
        this.destinoDlq = eventHubsActivo
                ? KafkaConfig.EVENT_HUB_DLQ + " (Azure Event Hubs)" : RabbitMQConfig.COLA_NOTIFICACIONES_DLQ;
    }

    /**
     * Registra en los logs la actualizacion del Kardex por cada evento de cola.notificaciones.
     * Si el evento trae datos invalidos lanza IllegalArgumentException: el listener lo rechaza
     * sin reencolar (default-requeue-rejected=false) y RabbitMQ lo deriva a cola.notificaciones.dlq.
     *
     * Con el perfil "eventhubs" escucha el event hub producto-eventos (consumer group "kardex")
     * y los eventos invalidos van a producto-eventos-dlq (ver KafkaConfig).
     */
    @RabbitListener(queues = RabbitMQConfig.COLA_NOTIFICACIONES,
            autoStartup = "${app.mensajeria.rabbit-activo:true}")
    @KafkaListener(topics = KafkaConfig.EVENT_HUB_PRODUCTOS, groupId = "kardex",
            autoStartup = "${app.mensajeria.eventhubs-activo:false}")
    public void registrarKardex(Map<String, Object> evento) {
        log.info("Evento recibido en {}: {}", origen, evento);

        Object productoId = evento.get("productoId");
        Object tipo = evento.get("tipo");

        if (!(productoId instanceof Number id) || id.longValue() <= 0
                || !(tipo instanceof String t) || t.isBlank()) {
            log.error("[GRAVE] Evento de Kardex invalido (productoId={}, tipo={}). Se envia a {}",
                    productoId, tipo, destinoDlq);
            throw new IllegalArgumentException("Evento de Kardex invalido: se requiere productoId > 0 y tipo");
        }

        log.info("Kardex actualizado: {} | producto {} ({} - {}) | stock={} | fecha={}",
                tipo, productoId, evento.get("codigo"), evento.get("nombre"),
                evento.get("stock"), evento.get("fecha"));
    }
}
