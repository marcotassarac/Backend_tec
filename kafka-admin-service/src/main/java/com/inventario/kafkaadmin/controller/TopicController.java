package com.inventario.kafkaadmin.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import com.inventario.kafkaadmin.dto.PartitionsRequest;
import com.inventario.kafkaadmin.dto.TopicConfigRequest;
import com.inventario.kafkaadmin.dto.TopicRequest;
import com.inventario.kafkaadmin.service.TopicService;

import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/topicos")
public class TopicController {

    private final TopicService service;

    public TopicController(TopicService service) {
        this.service = service;
    }

    @GetMapping
    public Set<String> listar() throws Exception {
        return service.listar();
    }

    @GetMapping("/{nombre}")
    public Map<String, Object> describir(@PathVariable String nombre) throws Exception {
        return service.describir(nombre);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, String> crear(@Valid @RequestBody TopicRequest req) throws Exception {
        service.crear(req);
        return Map.of("creado", req.nombre());
    }

    @PatchMapping("/{nombre}/particiones")
    public Map<String, Object> aumentarParticiones(@PathVariable String nombre,
                                                   @Valid @RequestBody PartitionsRequest req) throws Exception {
        service.aumentarParticiones(nombre, req.total());
        return Map.of("topico", nombre, "particiones", req.total());
    }

    @PatchMapping("/{nombre}/config")
    public Map<String, Object> alterarConfig(@PathVariable String nombre,
                                             @Valid @RequestBody TopicConfigRequest req) throws Exception {
        service.alterarConfig(nombre, req.configs());
        return Map.of("topico", nombre, "configModificada", req.configs());
    }

    @DeleteMapping("/{nombre}")
    public Map<String, String> eliminar(@PathVariable String nombre) throws Exception {
        service.eliminar(nombre);
        return Map.of("eliminado", nombre);
    }
}
