import http from "k6/http";
import { check, group, sleep } from "k6";

// Prueba de carga sobre los 5 microservicios del Gestor de Inventario (corrección de la
// Evaluación Parcial 2: la prueba original solo consultaba product-service y report-service).
// Mismo perfil que el criterio CA-31: rampa a 10 usuarios, 25 usuarios sostenidos y bajada.
// Cada iteración recorre un flujo real del OPERADOR: inicia sesión, consulta su perfil,
// categorías y productos, registra una entrada de 1 unidad, lista los movimientos y abre el reporte de stock y el kardex.

const HOST = __ENV.HOST || "host.docker.internal";
const URL = {
  auth: `http://${HOST}:8081`,
  category: `http://${HOST}:8082`,
  product: `http://${HOST}:8083`,
  inventory: `http://${HOST}:8084`,
  report: `http://${HOST}:8085`,
};
const SERVICIOS = ["auth", "category", "product", "inventory", "report"];

const umbrales = {
  http_req_duration: ["p(95)<800"],
  http_req_failed: ["rate<0.01"],
};
for (const s of SERVICIOS) {
  umbrales[`http_req_duration{servicio:${s}}`] = ["p(95)<800"];
  umbrales[`http_req_failed{servicio:${s}}`] = ["rate<0.01"];
}

export const options = {
  stages: [
    { duration: "10s", target: 10 },
    { duration: "20s", target: 25 },
    { duration: "10s", target: 0 },
  ],
  thresholds: umbrales,
};

const JSON_H = { "Content-Type": "application/json" };

function login() {
  const res = http.post(`${URL.auth}/api/auth/login`,
    JSON.stringify({ username: "operador", password: "operador123" }),
    { headers: JSON_H, tags: { servicio: "auth", endpoint: "POST /api/auth/login" } });
  check(res, { "auth login: 200 y token": (r) => r.status === 200 && !!r.json("token") });
  return res.json("token");
}

export function setup() {
  const token = login();
  const h = { Authorization: `Bearer ${token}` };
  const productos = http.get(`${URL.product}/api/productos`, { headers: h }).json();
  const activo = productos.find((p) => p.activo !== false) || productos[0];
  if (!activo) {
    throw new Error("No hay productos para la prueba");
  }
  return { productoId: activo.id };
}

export default function (data) {
  const token = login();
  const h = { headers: { Authorization: `Bearer ${token}`, ...JSON_H } };
  const tag = (s, e) => ({ ...h, tags: { servicio: s, endpoint: e } });

  group("auth-service", () => {
    const r = http.get(`${URL.auth}/api/auth/me`, tag("auth", "GET /api/auth/me"));
    check(r, { "auth me: 200": (x) => x.status === 200 });
  });
  group("category-service", () => {
    const r = http.get(`${URL.category}/api/categorias`, tag("category", "GET /api/categorias"));
    check(r, { "categorias: 200": (x) => x.status === 200 });
  });
  group("product-service", () => {
    const r = http.get(`${URL.product}/api/productos`, tag("product", "GET /api/productos"));
    check(r, { "productos: 200": (x) => x.status === 200 });
    const r2 = http.get(`${URL.product}/api/productos/${data.productoId}`, tag("product", "GET /api/productos/{id}"));
    check(r2, { "producto por id: 200": (x) => x.status === 200 });
  });
  group("inventory-service", () => {
    const r = http.post(`${URL.inventory}/api/movimientos`,
      JSON.stringify({ productoId: data.productoId, tipoMovimiento: "ENTRADA", cantidad: 1, motivo: "Prueba de carga k6" }),
      tag("inventory", "POST /api/movimientos"));
    check(r, { "movimiento: 201/200": (x) => x.status === 201 || x.status === 200 });
    const r2 = http.get(`${URL.inventory}/api/movimientos`, tag("inventory", "GET /api/movimientos"));
    check(r2, { "movimientos: 200": (x) => x.status === 200 });
  });
  group("report-service", () => {
    const r = http.get(`${URL.report}/api/reportes/stock-actual`, tag("report", "GET /api/reportes/stock-actual"));
    check(r, { "reporte: 200": (x) => x.status === 200 });
    const r2 = http.get(`${URL.report}/api/reportes/kardex/${data.productoId}`, tag("report", "GET /api/reportes/kardex/{id}"));
    check(r2, { "kardex: 200": (x) => x.status === 200 });
  });
  sleep(1);
}

