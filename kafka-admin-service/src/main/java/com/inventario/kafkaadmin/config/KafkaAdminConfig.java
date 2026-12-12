package com.inventario.kafkaadmin.config;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Configuration
public class KafkaAdminConfig {

    // AdminClient es el cliente oficial para administrar topicos, particiones y configuraciones
    @Bean(destroyMethod = "close")
    public AdminClient adminClient(@Value("${app.kafka.bootstrap-servers}") String bootstrap) {
        return AdminClient.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap
        ));
    }
}
