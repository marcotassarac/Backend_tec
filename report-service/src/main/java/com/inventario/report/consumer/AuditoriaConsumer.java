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
public class AuditoriaConsumer {

    private static final Logger log = LoggerFactory.getLogger(AuditoriaConsumer.class);

    /** Nombres que aparecen en los logs segun el broker activo (RabbitMQ o Azure Event Hubs). */
    private final String origen;
    private final String destinoDlq;

    public AuditoriaConsumer(@Value("${app.mensajeria.eventhubs-activo:false}") boolean eventHubsActivo) {
        this.origen = eventHubsActivo
                ? KafkaConfig.EVENT_HUB_PRODUCTOS + " (Azure Event Hubs, grupo auditoria)" : RabbitMQConfig.COLA_AUDITORIA;
        this.destinoDlq = eventHubsActivo
                ? KafkaConfig.EVENT_HUB_DLQ + " (Azure Event Hubs)" : RabbitMQConfig.COLA_AUDITORIA_DLQ;
    }

    /**
     * Deja un registro de auditoria por cada evento de cola.auditoria. Si el evento no trae
     * los datos minimos para auditarlo (tipo, productoId > 0, codigo y fecha) lanza
     * IllegalArgumentException: el listener lo rechaza sin reencolar
     * (default-requeue-rejected=false) y RabbitMQ lo deriva a cola.auditoria.dlq.
     *
     * Con el perfil "eventhubs" escucha el event hub producto-eventos (consumer group "auditoria")
     * y los eventos invalidos van a producto-eventos-dlq (ver KafkaConfig).
     */
    @RabbitListener(queues = RabbitMQConfig.COLA_AUDITORIA,
            autoStartup = "${app.mensajeria.rabbit-activo:true}")
    @KafkaListener(topics = KafkaConfig.EVENT_HUB_PRODUCTOS, groupId = "auditoria",
            autoStartup = "${app.mensajeria.eventhubs-activo:false}")
    public void registrarAuditoria(Map<String, Object> evento) {
        log.info("Evento recibido en {}: {}", origen, evento);

        Object productoId = evento.get("productoId");
        Object tipo = evento.get("tipo");
        Object codigo = evento.get("codigo");
        Object fecha = evento.get("fecha");

        if (!(productoId instanceof Number id) || id.longValue() <= 0
                || esTextoVacio(tipo) || esTextoVacio(codigo) || esTextoVacio(fecha)) {
            log.error("[GRAVE] Evento de auditoria invalido (productoId={}, tipo={}, codigo={}, fecha={}). Se envia a {}",
                    productoId, tipo, codigo, fecha, destinoDlq);
            throw new IllegalArgumentException(
                    "Evento de auditoria invalido: se requiere productoId > 0, tipo, codigo y fecha");
        }

        log.info("Auditoria registrada: {} | producto {} ({}) | fecha={}", tipo, productoId, codigo, fecha);
    }

    private boolean esTextoVacio(Object valor) {
        return !(valor instanceof String texto) || texto.isBlank();
    }
}
