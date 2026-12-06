package com.inventario.product.service;

import com.inventario.product.client.CategoryClient;
import com.inventario.product.dto.AjusteStockRequest;
import com.inventario.product.dto.ProductoRequest;
import com.inventario.product.dto.ProductoResponse;
import com.inventario.product.entity.Producto;
import com.inventario.product.exception.BusinessException;
import com.inventario.product.exception.ResourceNotFoundException;
import com.inventario.product.repository.ProductoRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

/**
 * Pruebas unitarias de ProductoService, con repositorio/cliente/rabbit mockeados para
 * aislar solo la logica de negocio de la clase.
 */
@ExtendWith(MockitoExtension.class)
class ProductoServiceTest {

    @Mock
    private ProductoRepository productoRepository;

    @Mock
    private CategoryClient categoryClient;

    @Mock
    private RabbitTemplate rabbitTemplate;

    private ProductoService productoService;

    private ProductoService buildService() {
        // INT-02: por defecto la categoria existe; los casos de categoria inexistente lo sobrescriben
        org.mockito.Mockito.lenient().when(categoryClient.existeCategoria(any(), any())).thenReturn(true);
        return new ProductoService(productoRepository, categoryClient, rabbitTemplate);
    }

    @Test
    void crear_conCodigoNuevo_debeGuardarElProducto() {
        productoService = buildService();
        ProductoRequest request = new ProductoRequest("PROD-100", "Teclado", "Teclado mecanico", 1L,
                BigDecimal.valueOf(25000), 10, 2, true);
        when(productoRepository.existsByCodigoIgnoreCase("PROD-100")).thenReturn(false);
        when(productoRepository.save(any(Producto.class))).thenAnswer(inv -> {
            Producto p = inv.getArgument(0);
            p.setId(1L);
            return p;
        });

        ProductoResponse response = productoService.crear(request, "Bearer x");

        assertThat(response.getId()).isEqualTo(1L);
        assertThat(response.getCodigo()).isEqualTo("PROD-100");
        assertThat(response.isStockBajo()).isFalse();
    }

    @Test
    void crear_conCodigoYaExistente_debeLanzarBusinessException() {
        productoService = buildService();
        ProductoRequest request = new ProductoRequest("PROD-100", "Teclado", null, 1L,
                BigDecimal.valueOf(25000), 10, 2, true);
        when(productoRepository.existsByCodigoIgnoreCase("PROD-100")).thenReturn(true);

        assertThatThrownBy(() -> productoService.crear(request, "Bearer x"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Ya existe un producto");
    }

    @Test
    void obtenerPorId_conIdInexistente_debeLanzarResourceNotFoundException() {
        productoService = buildService();
        when(productoRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productoService.obtenerPorId(999L, "Bearer x"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void obtenerPorId_conIdExistente_debeRetornarElProducto() {
        productoService = buildService();
        Producto producto = Producto.builder().id(1L).codigo("PROD-100").nombre("Teclado")
                .precio(BigDecimal.TEN).stock(10).stockMinimo(2).activo(true).build();
        when(productoRepository.findById(1L)).thenReturn(Optional.of(producto));

        ProductoResponse response = productoService.obtenerPorId(1L, null);

        assertThat(response.getCodigo()).isEqualTo("PROD-100");
    }

    @Test
    void ajustarStock_salidaConStockSuficiente_debeDescontarCorrectamente() {
        productoService = buildService();
        Producto producto = Producto.builder().id(1L).codigo("PROD-100").nombre("Teclado")
                .precio(BigDecimal.TEN).stock(10).stockMinimo(2).activo(true).build();
        when(productoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(producto));
        when(productoRepository.save(any(Producto.class))).thenAnswer(inv -> inv.getArgument(0));

        ProductoResponse response = productoService.ajustarStock(1L, new AjusteStockRequest("SALIDA", 4));

        assertThat(response.getStock()).isEqualTo(6);
    }

    @Test
    void ajustarStock_salidaConStockInsuficiente_debeLanzarBusinessException() {
        productoService = buildService();
        Producto producto = Producto.builder().id(1L).codigo("PROD-100").nombre("Teclado")
                .precio(BigDecimal.TEN).stock(3).stockMinimo(2).activo(true).build();
        when(productoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(producto));

        assertThatThrownBy(() -> productoService.ajustarStock(1L, new AjusteStockRequest("SALIDA", 5)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Stock insuficiente");
    }

    @Test
    void ajustarStock_conTipoInvalido_debeLanzarBusinessException() {
        productoService = buildService();
        Producto producto = Producto.builder().id(1L).codigo("PROD-100").nombre("Teclado")
                .precio(BigDecimal.TEN).stock(3).stockMinimo(2).activo(true).build();
        when(productoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(producto));

        assertThatThrownBy(() -> productoService.ajustarStock(1L, new AjusteStockRequest("TRASPASO", 1)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Tipo de movimiento invalido");
    }

    /**
     * DEF-03 (UAT Ciclo 1, criterio CA-17): actualizar() no validaba el codigo duplicado y la base de
     * datos respondia con un error 500 que exponia el SQL. Corregido: se rechaza con un mensaje claro.
     */
    @Test
    void actualizar_conCodigoDuplicadoDeOtroProducto_debeRechazarConMensajeClaro() {
        productoService = buildService();
        Producto productoAEditar = Producto.builder().id(2L).codigo("PROD-002").nombre("Mouse")
                .precio(BigDecimal.ONE).stock(5).stockMinimo(1).activo(true).build();
        when(productoRepository.findById(2L)).thenReturn(Optional.of(productoAEditar));
        when(productoRepository.existsByCodigoIgnoreCaseAndIdNot("PROD-001", 2L)).thenReturn(true);

        ProductoRequest request = new ProductoRequest("PROD-001", "Mouse", null, 1L,
                BigDecimal.ONE, 5, 1, true);

        assertThatThrownBy(() -> productoService.actualizar(2L, request, "Bearer x"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Ya existe un producto con el codigo PROD-001");
        verify(productoRepository, never()).save(any(Producto.class));
    }

    @Test
    void actualizar_manteniendoSuPropioCodigo_debeGuardar() {
        productoService = buildService();
        Producto productoAEditar = Producto.builder().id(2L).codigo("PROD-002").nombre("Mouse")
                .precio(BigDecimal.ONE).stock(5).stockMinimo(1).activo(true).build();
        when(productoRepository.findById(2L)).thenReturn(Optional.of(productoAEditar));
        when(productoRepository.existsByCodigoIgnoreCaseAndIdNot("PROD-002", 2L)).thenReturn(false);
        when(productoRepository.save(any(Producto.class))).thenAnswer(inv -> inv.getArgument(0));

        ProductoRequest request = new ProductoRequest("PROD-002", "Mouse gamer", null, 1L,
                BigDecimal.TEN, 5, 1, true);

        assertThat(productoService.actualizar(2L, request, "Bearer x").getNombre()).isEqualTo("Mouse gamer");
    }

    @Test
    void listar_conBearerToken_debePedirLasCategoriasUnaSolaVezParaTodoElListado() {
        // EST-01: antes se hacia una llamada a category-service por cada producto (N+1)
        productoService = buildService();
        Producto teclado = Producto.builder().id(1L).codigo("PROD-100").nombre("Teclado")
                .categoriaId(5L).precio(BigDecimal.TEN).stock(10).stockMinimo(2).activo(true).build();
        Producto mouse = Producto.builder().id(2L).codigo("PROD-101").nombre("Mouse")
                .categoriaId(5L).precio(BigDecimal.TEN).stock(10).stockMinimo(2).activo(true).build();
        when(productoRepository.findAll()).thenReturn(List.of(teclado, mouse));
        when(categoryClient.obtenerNombresCategorias("Bearer token-x")).thenReturn(Map.of(5L, "Perifericos"));

        List<ProductoResponse> resultado = productoService.listar("Bearer token-x");

        assertThat(resultado).hasSize(2);
        assertThat(resultado).extracting(ProductoResponse::getCategoriaNombre).containsOnly("Perifericos");
        verify(categoryClient, times(1)).obtenerNombresCategorias("Bearer token-x");
        verify(categoryClient, never()).obtenerNombreCategoria(any(), any());
    }

    @Test
    void obtenerPorId_conBearerToken_debeIncluirElNombreDeLaCategoria() {
        productoService = buildService();
        Producto producto = Producto.builder().id(1L).codigo("PROD-100").nombre("Teclado")
                .categoriaId(5L).precio(BigDecimal.TEN).stock(10).stockMinimo(2).activo(true).build();
        when(productoRepository.findById(1L)).thenReturn(java.util.Optional.of(producto));
        when(categoryClient.obtenerNombreCategoria(5L, "Bearer token-x")).thenReturn("Perifericos");

        assertThat(productoService.obtenerPorId(1L, "Bearer token-x").getCategoriaNombre()).isEqualTo("Perifericos");
    }

    @Test
    void listar_conCategoriaQueNoEstaEnElCache_debeConsultarSoloEsaCategoria() {
        productoService = buildService();
        Producto producto = Producto.builder().id(1L).codigo("PROD-100").nombre("Teclado")
                .categoriaId(9L).precio(BigDecimal.TEN).stock(10).stockMinimo(2).activo(true).build();
        when(productoRepository.findAll()).thenReturn(List.of(producto));
        when(categoryClient.obtenerNombresCategorias("Bearer token-x")).thenReturn(Map.of(5L, "Perifericos"));
        when(categoryClient.obtenerNombreCategoria(9L, "Bearer token-x")).thenReturn("Nueva");

        List<ProductoResponse> resultado = productoService.listar("Bearer token-x");

        assertThat(resultado.get(0).getCategoriaNombre()).isEqualTo("Nueva");
    }

    @Test
    void listar_sinBearerToken_noDebeConsultarElNombreDeCategoria() {
        productoService = buildService();
        Producto producto = Producto.builder().id(1L).codigo("PROD-100").nombre("Teclado")
                .categoriaId(5L).precio(BigDecimal.TEN).stock(10).stockMinimo(2).activo(true).build();
        when(productoRepository.findAll()).thenReturn(List.of(producto));

        List<ProductoResponse> resultado = productoService.listar(null);

        assertThat(resultado.get(0).getCategoriaNombre()).isNull();
    }

    @Test
    void eliminar_conIdExistente_debeDesactivarloSinBorrarlo() {
        productoService = buildService();
        Producto producto = Producto.builder().id(1L).codigo("PROD-100").nombre("Teclado")
                .precio(BigDecimal.TEN).stock(10).stockMinimo(2).activo(true).build();
        when(productoRepository.findById(1L)).thenReturn(Optional.of(producto));

        when(productoRepository.save(any(Producto.class))).thenAnswer(inv -> inv.getArgument(0));

        productoService.eliminar(1L);

        // DEF-05 (UAT Ciclo 1, CA-19): baja logica, el producto y su kardex se conservan
        assertThat(producto.isActivo()).isFalse();
        verify(productoRepository).save(producto);
        verify(productoRepository, never()).delete(any(Producto.class));
    }

    @Test
    void categoriaTieneProductos_debeConsultarAlRepositorio() {
        productoService = buildService();
        when(productoRepository.existsByCategoriaId(4L)).thenReturn(true);

        assertThat(productoService.categoriaTieneProductos(4L)).isTrue();
    }

    @Test
    void ajustarStock_entrada_debeSumarAlStockActual() {
        productoService = buildService();
        Producto producto = Producto.builder().id(1L).codigo("PROD-100").nombre("Teclado")
                .precio(BigDecimal.TEN).stock(10).stockMinimo(2).activo(true).build();
        when(productoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(producto));
        when(productoRepository.save(any(Producto.class))).thenAnswer(inv -> inv.getArgument(0));

        ProductoResponse response = productoService.ajustarStock(1L, new AjusteStockRequest("ENTRADA", 5));

        assertThat(response.getStock()).isEqualTo(15);
    }

    @Test
    void ajustarStock_dejandoStockPorDebajoDelMinimo_debeMarcarStockBajo() {
        productoService = buildService();
        Producto producto = Producto.builder().id(1L).codigo("PROD-100").nombre("Teclado")
                .precio(BigDecimal.TEN).stock(5).stockMinimo(10).activo(true).build();
        when(productoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(producto));
        when(productoRepository.save(any(Producto.class))).thenAnswer(inv -> inv.getArgument(0));

        ProductoResponse response = productoService.ajustarStock(1L, new AjusteStockRequest("ENTRADA", 1));

        assertThat(response.isStockBajo()).isTrue();
    }

    @Test
    void crear_conActivoNulo_debeQuedarActivoPorDefecto() {
        productoService = buildService();
        ProductoRequest request = new ProductoRequest("PROD-100", "Teclado", null, 1L,
                BigDecimal.valueOf(25000), 10, 2, null);
        when(productoRepository.existsByCodigoIgnoreCase("PROD-100")).thenReturn(false);
        when(productoRepository.save(any(Producto.class))).thenAnswer(inv -> inv.getArgument(0));

        ProductoResponse response = productoService.crear(request, "Bearer x");

        assertThat(response.isActivo()).isTrue();
    }

    @Test
    void crear_conActivoFalse_debeRespetarloComoInactivo() {
        productoService = buildService();
        ProductoRequest request = new ProductoRequest("PROD-100", "Teclado", null, 1L,
                BigDecimal.valueOf(25000), 10, 2, false);
        when(productoRepository.existsByCodigoIgnoreCase("PROD-100")).thenReturn(false);
        when(productoRepository.save(any(Producto.class))).thenAnswer(inv -> inv.getArgument(0));

        ProductoResponse response = productoService.crear(request, "Bearer x");

        assertThat(response.isActivo()).isFalse();
    }

    @Test
    void actualizar_conActivoNulo_noDebeModificarElEstadoActivo() {
        productoService = buildService();
        Producto producto = Producto.builder().id(1L).codigo("PROD-100").nombre("Teclado")
                .precio(BigDecimal.TEN).stock(10).stockMinimo(2).activo(true).build();
        when(productoRepository.findById(1L)).thenReturn(Optional.of(producto));
        when(productoRepository.save(any(Producto.class))).thenAnswer(inv -> inv.getArgument(0));
        ProductoRequest request = new ProductoRequest("PROD-100", "Teclado", null, 1L,
                BigDecimal.TEN, 10, 2, null);

        ProductoResponse response = productoService.actualizar(1L, request, "Bearer x");

        assertThat(response.isActivo()).isTrue();
    }

    @Test
    void crear_cuandoRabbitMqNoEstaDisponible_noDebeFallarLaCreacion() {
        productoService = buildService();
        ProductoRequest request = new ProductoRequest("PROD-100", "Teclado", null, 1L,
                BigDecimal.valueOf(25000), 10, 2, true);
        when(productoRepository.existsByCodigoIgnoreCase("PROD-100")).thenReturn(false);
        when(productoRepository.save(any(Producto.class))).thenAnswer(inv -> {
            Producto p = inv.getArgument(0);
            p.setId(1L);
            return p;
        });
        doThrow(new AmqpException("broker caido") {}).when(rabbitTemplate)
                .convertAndSend(anyString(), anyString(), any(Object.class));

        ProductoResponse response = productoService.crear(request, "Bearer x");

        assertThat(response.getId()).isEqualTo(1L);
    }

    // ---- Examen TCY0101: correcciones INT-01 e INT-02 detectadas por las pruebas de integracion ----

    /** INT-01: el ajuste de stock lee el producto con bloqueo; si no existe, responde no encontrado. */
    @Test
    void ajustarStock_conProductoInexistente_debeLanzarResourceNotFound() {
        productoService = buildService();
        when(productoRepository.findByIdForUpdate(77L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productoService.ajustarStock(77L, new AjusteStockRequest("ENTRADA", 1)))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(productoRepository, never()).findById(any());
    }

    /** INT-02: no se crea un producto asociado a una categoria que no existe. */
    @Test
    void crear_conCategoriaInexistente_debeRechazarSinGuardar() {
        productoService = buildService();
        ProductoRequest request = new ProductoRequest("PROD-404", "Teclado", null, 999L,
                BigDecimal.TEN, 1, 0, true);
        when(productoRepository.existsByCodigoIgnoreCase("PROD-404")).thenReturn(false);
        when(categoryClient.existeCategoria(999L, "Bearer x")).thenReturn(false);

        assertThatThrownBy(() -> productoService.crear(request, "Bearer x"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("categoria seleccionada no existe");
        verify(productoRepository, never()).save(any());
    }

    /** INT-02: tampoco se puede mover un producto existente a una categoria inexistente. */
    @Test
    void actualizar_conCategoriaInexistente_debeRechazarSinGuardar() {
        productoService = buildService();
        Producto producto = Producto.builder().id(1L).codigo("PROD-100").nombre("Teclado")
                .precio(BigDecimal.TEN).stock(10).stockMinimo(2).activo(true).build();
        ProductoRequest request = new ProductoRequest("PROD-100", "Teclado", null, 999L,
                BigDecimal.TEN, 10, 2, true);
        when(productoRepository.findById(1L)).thenReturn(Optional.of(producto));
        when(productoRepository.existsByCodigoIgnoreCaseAndIdNot("PROD-100", 1L)).thenReturn(false);
        when(categoryClient.existeCategoria(999L, "Bearer x")).thenReturn(false);

        assertThatThrownBy(() -> productoService.actualizar(1L, request, "Bearer x"))
                .isInstanceOf(BusinessException.class);
        verify(productoRepository, never()).save(any());
    }
}
