package com.inventario.inventory.consumer;

import com.inventario.inventory.config.KafkaConfig;
import com.inventario.inventory.config.RabbitMQConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class InventoryConsumer {

    private static final Logger log = LoggerFactory.getLogger(InventoryConsumer.class);

    /** Nombres que aparecen en los logs segun el broker activo (RabbitMQ o Azure Event Hubs). */
    private final String origen;
    private final String destinoDlq;

    public InventoryConsumer(@Value("${app.mensajeria.eventhubs-activo:false}") boolean eventHubsActivo) {
        this.origen = eventHubsActivo
                ? KafkaConfig.EVENT_HUB_PRODUCTOS + " (Azure Event Hubs, grupo inventario)" : RabbitMQConfig.COLA_INVENTARIO;
        this.destinoDlq = eventHubsActivo
                ? KafkaConfig.EVENT_HUB_DLQ + " (Azure Event Hubs)" : RabbitMQConfig.COLA_INVENTARIO_DLQ;
    }

    /**
     * Procesa los eventos de producto de cola.inventario. Si el evento trae datos invalidos
     * lanza IllegalArgumentException: el listener lo rechaza sin reencolar
     * (default-requeue-rejected=false) y RabbitMQ lo deriva a cola.inventario.dlq.
     *
     * Con el perfil "eventhubs" escucha el event hub producto-eventos (consumer group "inventario")
     * y los eventos invalidos van a producto-eventos-dlq (ver KafkaConfig).
     */
    @RabbitListener(queues = RabbitMQConfig.COLA_INVENTARIO,
            autoStartup = "${app.mensajeria.rabbit-activo:true}")
    @KafkaListener(topics = KafkaConfig.EVENT_HUB_PRODUCTOS, groupId = "inventario",
            autoStartup = "${app.mensajeria.eventhubs-activo:false}")
    public void procesarEvento(Map<String, Object> evento) {
        log.info("Evento recibido en {}: {}", origen, evento);

        long productoId = leerNumero(evento, "productoId");
        // Los eventos de movimiento traen "cantidad"; los de producto solo traen "stock"
        String campoCantidad = evento.containsKey("cantidad") ? "cantidad" : "stock";
        long cantidad = leerNumero(evento, campoCantidad);

        if (productoId <= 0 || cantidad <= 0) {
            log.error("[GRAVE] Evento de inventario invalido (productoId={}, {}={}). Se envia a {}",
                    productoId, campoCantidad, cantidad, destinoDlq);
            throw new IllegalArgumentException("Evento de inventario invalido: productoId y "
                    + campoCantidad + " deben ser mayores a 0");
        }

        // Simulacion del procesamiento del evento
        log.info("Inventario procesado: evento {} del producto {} ({}), {}={}",
                evento.get("tipo"), productoId, evento.get("codigo"), campoCantidad, cantidad);
    }

    private long leerNumero(Map<String, Object> evento, String campo) {
        Object valor = evento.get(campo);
        if (valor instanceof Number numero) {
            return numero.longValue();
        }
        log.error("[GRAVE] Evento de inventario sin campo numerico '{}': {}", campo, evento);
        throw new IllegalArgumentException("El campo '" + campo + "' es obligatorio y debe ser numerico");
    }
}
