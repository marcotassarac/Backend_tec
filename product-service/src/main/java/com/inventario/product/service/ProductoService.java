package com.inventario.product.service;

import com.inventario.product.client.CategoryClient;
import com.inventario.product.config.RabbitMQConfig;
import com.inventario.product.dto.AjusteStockRequest;
import com.inventario.product.dto.ProductoRequest;
import com.inventario.product.dto.ProductoResponse;
import com.inventario.product.entity.Producto;
import com.inventario.product.exception.BusinessException;
import com.inventario.product.exception.ResourceNotFoundException;
import com.inventario.product.repository.ProductoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ProductoService {

    private static final Logger log = LoggerFactory.getLogger(ProductoService.class);

    private final ProductoRepository productoRepository;
    private final CategoryClient categoryClient;
    private final RabbitTemplate rabbitTemplate;

    public ProductoService(ProductoRepository productoRepository, CategoryClient categoryClient,
                           RabbitTemplate rabbitTemplate) {
        this.productoRepository = productoRepository;
        this.categoryClient = categoryClient;
        this.rabbitTemplate = rabbitTemplate;
    }

    public List<ProductoResponse> listar(String bearerToken) {
        // EST-01: una sola llamada a category-service para todo el listado (antes, una por producto)
        Map<Long, String> nombres = bearerToken != null
                ? categoryClient.obtenerNombresCategorias(bearerToken)
                : Map.of();
        return productoRepository.findAll().stream()
                .map(p -> construir(p, nombreCategoria(p, nombres, bearerToken)))
                .toList();
    }

    private String nombreCategoria(Producto producto, Map<Long, String> nombres, String bearerToken) {
        String nombre = nombres.get(producto.getCategoriaId());
        if (nombre == null && bearerToken != null) {
            // categoria creada despues de la ultima carga del cache: se consulta solo esa
            return categoryClient.obtenerNombreCategoria(producto.getCategoriaId(), bearerToken);
        }
        return nombre;
    }

    public ProductoResponse obtenerPorId(Long id, String bearerToken) {
        return toResponse(buscarOFallar(id), bearerToken);
    }

    public ProductoResponse crear(ProductoRequest request, String bearerToken) {
        if (productoRepository.existsByCodigoIgnoreCase(request.getCodigo())) {
            throw new BusinessException("Ya existe un producto con el codigo " + request.getCodigo());
        }
        validarCategoria(request.getCategoriaId(), bearerToken);
        Producto producto = Producto.builder()
                .codigo(request.getCodigo())
                .nombre(request.getNombre())
                .descripcion(request.getDescripcion())
                .categoriaId(request.getCategoriaId())
                .precio(request.getPrecio())
                .stock(request.getStock())
                .stockMinimo(request.getStockMinimo())
                .activo(request.getActivo() == null || request.getActivo())
                .build();
        Producto guardado = productoRepository.save(producto);
        publicarEvento("PRODUCTO_CREADO", guardado);
        return toResponse(guardado, null);
    }

    public ProductoResponse actualizar(Long id, ProductoRequest request, String bearerToken) {
        Producto producto = buscarOFallar(id);
        if (productoRepository.existsByCodigoIgnoreCaseAndIdNot(request.getCodigo(), id)) {
            throw new BusinessException("Ya existe un producto con el codigo " + request.getCodigo());
        }
        validarCategoria(request.getCategoriaId(), bearerToken);
        producto.setCodigo(request.getCodigo());
        producto.setNombre(request.getNombre());
        producto.setDescripcion(request.getDescripcion());
        producto.setCategoriaId(request.getCategoriaId());
        producto.setPrecio(request.getPrecio());
        producto.setStock(request.getStock());
        producto.setStockMinimo(request.getStockMinimo());
        if (request.getActivo() != null) {
            producto.setActivo(request.getActivo());
        }
        producto.setFechaActualizacion(LocalDateTime.now());
        return toResponse(productoRepository.save(producto), null);
    }

    /**
     * Baja logica: el producto queda inactivo en vez de borrarse, para que su historial de
     * movimientos (kardex) siga consultable en Reportes y no se pierda la trazabilidad.
     */
    public void eliminar(Long id) {
        Producto producto = buscarOFallar(id);
        producto.setActivo(false);
        producto.setFechaActualizacion(LocalDateTime.now());
        Producto guardado = productoRepository.save(producto);
        publicarEvento("PRODUCTO_ELIMINADO", guardado);
    }

    /** Lo consulta category-service antes de eliminar una categoria. */
    public boolean categoriaTieneProductos(Long categoriaId) {
        return productoRepository.existsByCategoriaId(categoriaId);
    }

    /**
     * Usado por inventory-service para reflejar un movimiento de entrada/salida en el stock.
     * INT-01 (Examen): la lectura, el calculo y el guardado ocurren en una transaccion con la
     * fila bloqueada; antes, dos compras simultaneas leian el mismo stock y una se perdia.
     */
    @Transactional
    public ProductoResponse ajustarStock(Long id, AjusteStockRequest request) {
        Producto producto = productoRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Producto no encontrado con id " + id));
        String tipo = request.getTipoMovimiento().toUpperCase();

        if ("ENTRADA".equals(tipo)) {
            producto.setStock(producto.getStock() + request.getCantidad());
        } else if ("SALIDA".equals(tipo)) {
            if (producto.getStock() < request.getCantidad()) {
                throw new BusinessException("Stock insuficiente. Stock actual: " + producto.getStock());
            }
            producto.setStock(producto.getStock() - request.getCantidad());
        } else {
            throw new BusinessException("Tipo de movimiento invalido: " + request.getTipoMovimiento());
        }

        producto.setFechaActualizacion(LocalDateTime.now());
        return toResponse(productoRepository.save(producto), null);
    }

    /**
     * Simula un evento de dominio enviandolo a cola.inventario y cola.notificaciones
     * por pedidos.direct. Si RabbitMQ no esta disponible solo se registra el error,
     * para no hacer fallar una operacion que ya quedo guardada.
     */
    private void publicarEvento(String tipo, Producto producto) {
        Map<String, Object> evento = new LinkedHashMap<>();
        evento.put("tipo", tipo);
        evento.put("productoId", producto.getId());
        evento.put("codigo", producto.getCodigo());
        evento.put("nombre", producto.getNombre());
        evento.put("stock", producto.getStock());
        evento.put("fecha", LocalDateTime.now().toString());

        try {
            rabbitTemplate.convertAndSend(RabbitMQConfig.DIRECT_EXCHANGE, RabbitMQConfig.COLA_INVENTARIO, evento);
            rabbitTemplate.convertAndSend(RabbitMQConfig.DIRECT_EXCHANGE, RabbitMQConfig.COLA_NOTIFICACIONES, evento);
            log.info("Evento {} publicado para producto {}", tipo, producto.getId());
        } catch (AmqpException ex) {
            log.error("No se pudo publicar el evento {} del producto {}: {}", tipo, producto.getId(), ex.getMessage());
        }
    }

    /**
     * INT-02 (Examen): un producto solo puede quedar asociado a una categoria que exista en
     * category-service. Si el servicio no responde, CategoryClient rechaza la operacion.
     */
    private void validarCategoria(Long categoriaId, String bearerToken) {
        if (!categoryClient.existeCategoria(categoriaId, bearerToken)) {
            throw new BusinessException("La categoria seleccionada no existe");
        }
    }

    private Producto buscarOFallar(Long id) {
        return productoRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Producto no encontrado con id " + id));
    }

    private ProductoResponse toResponse(Producto producto, String bearerToken) {
        String categoriaNombre = bearerToken != null
                ? categoryClient.obtenerNombreCategoria(producto.getCategoriaId(), bearerToken)
                : null;
        return construir(producto, categoriaNombre);
    }

    private ProductoResponse construir(Producto producto, String categoriaNombre) {
        return ProductoResponse.builder()
                .id(producto.getId())
                .codigo(producto.getCodigo())
                .nombre(producto.getNombre())
                .descripcion(producto.getDescripcion())
                .categoriaId(producto.getCategoriaId())
                .categoriaNombre(categoriaNombre)
                .precio(producto.getPrecio())
                .stock(producto.getStock())
                .stockMinimo(producto.getStockMinimo())
                .stockBajo(producto.getStock() < producto.getStockMinimo())
                .activo(producto.isActivo())
                .fechaCreacion(producto.getFechaCreacion())
                .fechaActualizacion(producto.getFechaActualizacion())
                .build();
    }
}
