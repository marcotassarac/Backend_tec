package com.inventario.kafkaadmin.service;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AlterConfigOp;
import org.apache.kafka.clients.admin.ConfigEntry;
import org.apache.kafka.clients.admin.ListTopicsOptions;
import org.apache.kafka.clients.admin.NewPartitions;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.ConfigResource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.inventario.kafkaadmin.dto.TopicRequest;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

@Service
public class TopicService {

    private final AdminClient admin;
    private final long timeoutSeconds;

    public TopicService(AdminClient admin,
                        @Value("${app.kafka.request-timeout-seconds:10}") long timeoutSeconds) {
        this.admin = admin;
        this.timeoutSeconds = timeoutSeconds;
    }

    public Set<String> listar() throws Exception {
        return admin.listTopics(new ListTopicsOptions().listInternal(false))
                .names().get(timeoutSeconds, TimeUnit.SECONDS);
    }

    public Map<String, Object> describir(String nombre) throws Exception {
        var desc = admin.describeTopics(List.of(nombre)).allTopicNames()
                .get(timeoutSeconds, TimeUnit.SECONDS).get(nombre);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("nombre", desc.name());
        out.put("particiones", desc.partitions().size());
        out.put("replicationFactor", desc.partitions().isEmpty() ? 0
                : desc.partitions().get(0).replicas().size());
        out.put("lideres", desc.partitions().stream()
                .map(p -> p.leader() == null ? -1 : p.leader().id()).toList());
        return out;
    }

    public void crear(TopicRequest req) throws Exception {
        NewTopic topic = new NewTopic(req.nombre(), req.particiones(), req.replicationFactor())
                .configs(req.configs());
        admin.createTopics(List.of(topic)).all().get(timeoutSeconds, TimeUnit.SECONDS);
    }

    public void aumentarParticiones(String nombre, int total) throws Exception {
        admin.createPartitions(Map.of(nombre, NewPartitions.increaseTo(total)))
                .all().get(timeoutSeconds, TimeUnit.SECONDS);
    }

    public void alterarConfig(String nombre, Map<String, String> configs) throws Exception {
        ConfigResource recurso = new ConfigResource(ConfigResource.Type.TOPIC, nombre);
        Collection<AlterConfigOp> ops = new ArrayList<>();
        configs.forEach((k, v) ->
                ops.add(new AlterConfigOp(new ConfigEntry(k, v), AlterConfigOp.OpType.SET)));
        admin.incrementalAlterConfigs(Map.of(recurso, ops))
                .all().get(timeoutSeconds, TimeUnit.SECONDS);
    }

    public void eliminar(String nombre) throws Exception {
        admin.deleteTopics(List.of(nombre)).all().get(timeoutSeconds, TimeUnit.SECONDS);
    }
}
