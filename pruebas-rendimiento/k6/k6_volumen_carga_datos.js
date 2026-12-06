import http from "k6/http";
import { check } from "k6";

// Prueba de VOLUMEN (Examen TCY0101) - fase 1: carga de datos.
// Inserta productos por la API real (como lo haria un ADMIN) hasta llegar al volumen
// objetivo. La fase 2 (medicion) se hace con k6_carga_estres.js, el mismo perfil de
// 25 usuarios del criterio CA-31, para comparar el tiempo de respuesta segun el volumen.
//
// Uso: k6 run -e CANTIDAD=1000 -e PREFIJO=VOL1K k6_volumen_carga_datos.js

const CANTIDAD = parseInt(__ENV.CANTIDAD || "1000", 10);
const PREFIJO = __ENV.PREFIJO || "VOL";

export const options = {
  scenarios: {
    carga_datos: { executor: "shared-iterations", vus: 20, iterations: CANTIDAD, maxDuration: "10m" },
  },
  thresholds: { checks: ["rate>0.99"] },
};

const AUTH_URL = "http://host.docker.internal:8081";
const CATEGORY_URL = "http://host.docker.internal:8082";
const PRODUCT_URL = "http://host.docker.internal:8083";

export function setup() {
  const login = http.post(`${AUTH_URL}/api/auth/login`,
    JSON.stringify({ username: "admin", password: "admin123" }),
    { headers: { "Content-Type": "application/json" } });
  const token = login.json("token");
  const categorias = http.get(`${CATEGORY_URL}/api/categorias`, { headers: { Authorization: `Bearer ${token}` } }).json();
  return { token, categoriaIds: categorias.map((c) => c.id) };
}

export default function (data) {
  const n = __ITER + 1 + __VU * 1000000;
  const body = {
    codigo: `${PREFIJO}-${n}`,
    nombre: `Producto de volumen ${PREFIJO} ${n}`,
    descripcion: "Dato generado para la prueba de volumen",
    categoriaId: data.categoriaIds[n % data.categoriaIds.length],
    precio: 1000 + (n % 50000),
    stock: n % 200,
    stockMinimo: 10,
    activo: true,
  };
  const res = http.post(`${PRODUCT_URL}/api/productos`, JSON.stringify(body), {
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${data.token}` },
  });
  check(res, { "producto creado (201)": (r) => r.status === 201 });
}
