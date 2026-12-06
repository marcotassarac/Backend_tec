package com.inventario.integracion;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pruebas de integracion entre el modulo de INGRESO DE PRODUCTOS (product-service, :8083)
 * y el modulo de INGRESO DE COMPRAS (inventory-service, :8084, movimiento ENTRADA).
 *
 * <p>Una compra recorre: inventory-service valida el producto en product-service (GET),
 * le pide ajustar el stock (POST /ajustar-stock) y registra el movimiento en el kardex.
 * Estas pruebas verifican esa integracion de punta a punta, sin mocks.
 *
 * <p>Tecnicas de diseno: particion de equivalencia (clases validas e invalidas de cantidad,
 * tipo, producto y precio), analisis de valores limite (cantidad 0/1, precio 0/0,01),
 * transicion de estados (producto activo a inactivo) y prueba de concurrencia.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class IntegracionProductoCompraTest {

    private static String admin;
    private static String operador;
    private static long categoriaId;

    @BeforeAll
    static void prepararDatos() {
        admin = Api.token("admin", Api.ADMIN_PASSWORD);
        operador = Api.token("operador", Api.OPERADOR_PASSWORD);
        Api.Respuesta cat = Api.enviar("POST", Api.CATEGORY + "/api/categorias", admin,
                Map.of("nombre", "IT Compras " + sufijo(), "descripcion", "Categoria de pruebas de integracion"));
        assertTrue(cat.status() == 201 || cat.status() == 200, "No se pudo crear la categoria de prueba: " + cat.body());
        categoriaId = cat.body().get("id").asLong();
    }

    // ---------------------------------------------------------------- casos

    @Test
    @Order(1)
    @DisplayName("IT-01 Producto creado queda disponible para registrar compras")
    void it01_productoCreadoQuedaDisponibleParaCompras() {
        JsonNode producto = crearProducto(5, new BigDecimal("1500"));
        Api.Respuesta compra = comprar(producto.get("id").asLong(), 3);

        assertEquals(201, compra.status(), "La compra deberia registrarse: " + compra.body());
        assertEquals(producto.get("codigo").asText(), compra.body().get("productoCodigo").asText());
        assertEquals("ENTRADA", compra.body().get("tipoMovimiento").asText());
    }

    @Test
    @Order(2)
    @DisplayName("IT-02 La compra suma stock en product-service y el kardex guarda el mismo saldo")
    void it02_compraActualizaStockYKardexConsistentes() {
        long id = crearProducto(5, new BigDecimal("990")).get("id").asLong();

        Api.Respuesta compra = comprar(id, 7);

        assertEquals(201, compra.status());
        assertEquals(12, stockDe(id), "product-service deberia tener 5 + 7 = 12");
        assertEquals(12, compra.body().get("stockResultante").asInt(), "el kardex debe guardar el saldo real");
        assertEquals(1, movimientosDe(id).size());
    }

    @Test
    @Order(3)
    @DisplayName("IT-03 Valor limite valido: compra de 1 unidad")
    void it03_compraDeUnaUnidad() {
        long id = crearProducto(0, new BigDecimal("100")).get("id").asLong();

        assertEquals(201, comprar(id, 1).status());
        assertEquals(1, stockDe(id));
    }

    @Test
    @Order(4)
    @DisplayName("IT-04 Valor limite invalido: compra de 0 unidades se rechaza sin tocar el stock")
    void it04_compraDeCeroUnidadesSeRechaza() {
        long id = crearProducto(4, new BigDecimal("100")).get("id").asLong();

        Api.Respuesta r = comprar(id, 0);

        assertEquals(400, r.status());
        assertEquals(4, stockDe(id));
        assertEquals(0, movimientosDe(id).size());
    }

    @Test
    @Order(5)
    @DisplayName("IT-05 Clase invalida: compra con cantidad negativa se rechaza")
    void it05_compraConCantidadNegativaSeRechaza() {
        long id = crearProducto(4, new BigDecimal("100")).get("id").asLong();

        assertEquals(400, comprar(id, -5).status());
        assertEquals(4, stockDe(id));
    }

    @Test
    @Order(6)
    @DisplayName("IT-06 Compra de un producto inexistente responde 404 y no deja kardex")
    void it06_compraDeProductoInexistente() {
        long inexistente = 9_000_000L + ThreadLocalRandom.current().nextInt(100_000);

        Api.Respuesta r = comprar(inexistente, 3);

        assertEquals(404, r.status());
        assertEquals(0, movimientosDe(inexistente).size());
    }

    @Test
    @Order(7)
    @DisplayName("IT-07 Transicion de estado: un producto dado de baja ya no acepta compras")
    void it07_productoInactivoNoAceptaCompras() {
        long id = crearProducto(6, new BigDecimal("100")).get("id").asLong();
        assertEquals(204, Api.enviar("DELETE", Api.PRODUCT + "/api/productos/" + id, admin, null).status());

        Api.Respuesta r = comprar(id, 2);

        assertEquals(400, r.status());
        assertEquals(6, stockDe(id), "el stock de un producto inactivo no debe cambiar");
    }

    @Test
    @Order(8)
    @DisplayName("IT-08 Clase invalida: tipo de movimiento desconocido se rechaza")
    void it08_tipoDeMovimientoInvalido() {
        long id = crearProducto(2, new BigDecimal("100")).get("id").asLong();

        Api.Respuesta r = Api.enviar("POST", Api.INVENTORY + "/api/movimientos", operador,
                Map.of("productoId", id, "tipoMovimiento", "DEVOLUCION", "cantidad", 1, "motivo", "IT"));

        assertEquals(400, r.status());
        assertEquals(2, stockDe(id));
    }

    @Test
    @Order(9)
    @DisplayName("IT-09 Seguridad: compra sin token responde 401 y no altera el stock")
    void it09_compraSinTokenSeRechaza() {
        long id = crearProducto(2, new BigDecimal("100")).get("id").asLong();

        Api.Respuesta r = Api.enviar("POST", Api.INVENTORY + "/api/movimientos", null,
                Map.of("productoId", id, "tipoMovimiento", "ENTRADA", "cantidad", 1, "motivo", "IT"));

        assertEquals(401, r.status());
        assertEquals(2, stockDe(id));
    }

    @Test
    @Order(10)
    @DisplayName("IT-10 Salida mayor al stock comprado se rechaza sin dejar kardex")
    void it10_salidaMayorAlStockComprado() {
        long id = crearProducto(0, new BigDecimal("100")).get("id").asLong();
        comprar(id, 3);

        Api.Respuesta r = Api.enviar("POST", Api.INVENTORY + "/api/movimientos", operador,
                Map.of("productoId", id, "tipoMovimiento", "SALIDA", "cantidad", 4, "motivo", "IT venta"));

        assertEquals(400, r.status());
        assertTrue(r.body().path("message").asText().contains("Stock insuficiente"), r.body().toString());
        assertEquals(3, stockDe(id));
        assertEquals(1, movimientosDe(id).size(), "solo debe existir la compra");
    }

    @Test
    @Order(11)
    @DisplayName("IT-11 Compras sucesivas se acumulan y el kardex conserva cada saldo")
    void it11_comprasSucesivasSeAcumulan() {
        long id = crearProducto(10, new BigDecimal("100")).get("id").asLong();

        comprar(id, 1);
        comprar(id, 2);
        comprar(id, 3);

        assertEquals(16, stockDe(id));
        List<Integer> saldos = new ArrayList<>();
        movimientosDe(id).forEach(m -> saldos.add(m.get("stockResultante").asInt()));
        assertTrue(saldos.containsAll(List.of(11, 13, 16)), "saldos del kardex: " + saldos);
    }

    @Test
    @Order(12)
    @DisplayName("IT-12 Concurrencia: 20 compras simultaneas de 1 unidad suman exactamente 20")
    void it12_comprasConcurrentesNoPierdenStock() throws Exception {
        long id = crearProducto(0, new BigDecimal("100")).get("id").asLong();
        int compras = 20;

        ExecutorService pool = Executors.newFixedThreadPool(compras);
        List<Future<Api.Respuesta>> resultados = new ArrayList<>();
        for (int i = 0; i < compras; i++) {
            resultados.add(pool.submit(() -> comprar(id, 1)));
        }
        Map<Integer, Integer> porStatus = new HashMap<>();
        for (Future<Api.Respuesta> f : resultados) {
            porStatus.merge(f.get().status(), 1, Integer::sum);
        }
        pool.shutdown();

        int registradas = porStatus.getOrDefault(201, 0);
        assertEquals(registradas, stockDe(id),
                "El stock debe ser igual a las compras registradas (" + registradas + "). Respuestas: " + porStatus);
        assertEquals(compras, registradas, "Todas las compras deberian registrarse. Respuestas: " + porStatus);
    }

    @Test
    @Order(13)
    @DisplayName("IT-13 Valor limite: producto con precio 0 no debe ingresarse (USA-04)")
    void it13_productoConPrecioCeroSeRechaza() {
        Api.Respuesta r = Api.enviar("POST", Api.PRODUCT + "/api/productos", admin,
                cuerpoProducto("IT0-" + sufijo(), 0, BigDecimal.ZERO));

        assertEquals(400, r.status(), "Un producto con precio 0 deberia rechazarse: " + r.body());
    }

    @Test
    @Order(14)
    @DisplayName("IT-14 Valor limite: producto con precio 0,01 se acepta")
    void it14_productoConPrecioMinimoSeAcepta() {
        Api.Respuesta r = Api.enviar("POST", Api.PRODUCT + "/api/productos", admin,
                cuerpoProducto("IT1-" + sufijo(), 0, new BigDecimal("0.01")));

        assertEquals(201, r.status(), r.body().toString());
    }

    @Test
    @Order(15)
    @DisplayName("IT-15 Metodo HTTP no soportado en compras responde 405 y no 500")
    void it15_metodoNoSoportadoResponde405() {
        Api.Respuesta compras = Api.enviar("PUT", Api.INVENTORY + "/api/movimientos", operador,
                Map.of("productoId", 1, "tipoMovimiento", "ENTRADA", "cantidad", 1, "motivo", "IT"));
        Api.Respuesta productos = Api.enviar("PATCH", Api.PRODUCT + "/api/productos", admin, Map.of());

        assertEquals(405, compras.status(), "inventory-service: " + compras.body());
        assertEquals(405, productos.status(), "product-service: " + productos.body());
    }

    @Test
    @Order(16)
    @DisplayName("IT-16 Producto con categoria inexistente no se ingresa")
    void it16_productoConCategoriaInexistente() {
        Map<String, Object> cuerpo = new HashMap<>(cuerpoProducto("ITC-" + sufijo(), 0, new BigDecimal("100")));
        cuerpo.put("categoriaId", 9_999_999L);

        Api.Respuesta r = Api.enviar("POST", Api.PRODUCT + "/api/productos", admin, cuerpo);

        assertTrue(r.status() == 400 || r.status() == 404, "Esperado 400/404, obtenido " + r.status() + " " + r.body());
    }

    // ---------------------------------------------------------------- apoyo

    private static String sufijo() {
        return Long.toString(System.nanoTime() % 1_000_000_000L, 36) + ThreadLocalRandom.current().nextInt(1000);
    }

    private static Map<String, Object> cuerpoProducto(String codigo, int stock, BigDecimal precio) {
        return Map.of("codigo", codigo, "nombre", "Producto " + codigo, "descripcion", "Prueba de integracion",
                "categoriaId", categoriaId, "precio", precio, "stock", stock, "stockMinimo", 1, "activo", true);
    }

    private static JsonNode crearProducto(int stock, BigDecimal precio) {
        Api.Respuesta r = Api.enviar("POST", Api.PRODUCT + "/api/productos", admin,
                cuerpoProducto("IT-" + sufijo(), stock, precio));
        assertEquals(201, r.status(), "No se pudo crear el producto de prueba: " + r.body());
        return r.body();
    }

    private static Api.Respuesta comprar(long productoId, int cantidad) {
        return Api.enviar("POST", Api.INVENTORY + "/api/movimientos", operador, Map.of(
                "productoId", productoId, "tipoMovimiento", "ENTRADA", "cantidad", cantidad,
                "motivo", "Compra a proveedor (prueba de integracion)"));
    }

    private static int stockDe(long productoId) {
        Api.Respuesta r = Api.enviar("GET", Api.PRODUCT + "/api/productos/" + productoId, admin, null);
        assertEquals(200, r.status(), r.body().toString());
        return r.body().get("stock").asInt();
    }

    private static List<JsonNode> movimientosDe(long productoId) {
        Api.Respuesta r = Api.enviar("GET", Api.INVENTORY + "/api/movimientos?productoId=" + productoId, operador, null);
        assertEquals(200, r.status(), r.body().toString());
        List<JsonNode> lista = new ArrayList<>();
        r.body().forEach(lista::add);
        return lista;
    }
}
