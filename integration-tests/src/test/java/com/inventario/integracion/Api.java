package com.inventario.integracion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/** Cliente HTTP minimo para las pruebas de integracion (sin mocks: llamadas reales a los servicios). */
final class Api {

    static final String AUTH = System.getProperty("auth.url", "http://localhost:8081");
    static final String CATEGORY = System.getProperty("category.url", "http://localhost:8082");
    static final String PRODUCT = System.getProperty("product.url", "http://localhost:8083");
    static final String INVENTORY = System.getProperty("inventory.url", "http://localhost:8084");

    static final String ADMIN_PASSWORD = System.getProperty("admin.password", "admin123");
    static final String OPERADOR_PASSWORD = System.getProperty("operador.password", "operador123");

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private static final ObjectMapper JSON = new ObjectMapper();

    private Api() {
    }

    record Respuesta(int status, JsonNode body) {
    }

    static String token(String usuario, String password) {
        Respuesta r = enviar("POST", AUTH + "/api/auth/login", null, Map.of("username", usuario, "password", password));
        if (r.status() != 200 || !r.body().hasNonNull("token")) {
            throw new IllegalStateException("No se pudo iniciar sesion como " + usuario + ": " + r.status() + " " + r.body());
        }
        return r.body().get("token").asText();
    }

    static Respuesta enviar(String metodo, String url, String token, Object cuerpo) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20));
            if (token != null) {
                b.header("Authorization", "Bearer " + token);
            }
            if (cuerpo != null) {
                b.header("Content-Type", "application/json");
                b.method(metodo, HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(cuerpo)));
            } else {
                b.method(metodo, HttpRequest.BodyPublishers.noBody());
            }
            HttpResponse<String> resp = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode body = resp.body() == null || resp.body().isBlank()
                    ? JSON.createObjectNode() : JSON.readTree(resp.body());
            return new Respuesta(resp.statusCode(), body);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        } catch (Exception ex) {
            throw new IllegalStateException("Fallo la llamada " + metodo + " " + url + ": " + ex.getMessage(), ex);
        }
    }
}
