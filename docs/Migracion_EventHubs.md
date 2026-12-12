# Migración de la mensajería a Azure Event Hubs — Guía y demo

Proyecto: `Backend_tec` · Rama: `feature/event-hubs`

La mensajería (hoy RabbitMQ local, y el clúster Kafka de `kafka/docker-compose.yml`) pasa a **Azure Event Hubs**, usando su endpoint compatible con Kafka.

**Nada se rompe:** el cambio es un **interruptor**. Sin perfil, todo funciona con RabbitMQ exactamente igual que antes. Con el perfil `eventhubs`, los mismos servicios publican y consumen en Azure. Si algo falla durante la demo, se vuelve a RabbitMQ quitando el perfil.

---

## 1. Qué cambió

| Antes (RabbitMQ local) | Ahora (Azure Event Hubs) |
|---|---|
| product-service publica **3 veces** (una por cola) | Publica **1 vez** en el event hub `producto-eventos` |
| `cola.inventario`, `cola.notificaciones`, `cola.auditoria` | 1 event hub leído por 3 *consumer groups*: `inventario`, `kardex`, `auditoria` (cada grupo recibe su copia) |
| DLX `pedidos.dlx` + 3 DLQ | Event hub `producto-eventos-dlq` + `DefaultErrorHandler` con `DeadLetterPublishingRecoverer` (`KafkaConfig.java`) |
| `default-requeue-rejected=false` | `IllegalArgumentException` → directo a la DLQ, sin reintentos |
| Clúster Kafka de 3 brokers en Docker | Namespace de Event Hubs: Azure maneja las réplicas y los servidores |
| Usuario `guest/guest`, sin cifrado | Clave SAS con permisos **Enviar/Escuchar**, TLS, puerto 9093, guardada en variable de entorno |

Archivos tocados:

- `pom.xml` (x3): dependencia `spring-kafka`.
- `application-eventhubs.properties` (x3, nuevo): conexión a Azure.
- `application.properties` (x3): interruptores `app.mensajeria.rabbit-activo` / `app.mensajeria.eventhubs-activo`.
- `ProductoService.java`: método `publicarEnEventHubs`. Usa el id del producto como clave, así los eventos de un mismo producto mantienen el orden.
- `InventoryConsumer`, `ReportConsumer`, `AuditoriaConsumer`: un `@KafkaListener` al lado del `@RabbitListener`, y cada uno se activa según el perfil. La lógica de validación no cambió.
- `KafkaConfig.java` (nuevo, en inventory y report): la DLQ.

**Por qué con la API de Kafka y no con el SDK de Event Hubs:** Event Hubs habla el protocolo Kafka. El mismo código sirve para un Kafka local y para Azure; solo cambia la configuración.

---

## 2. Crear los recursos en Azure (portal, ~10 minutos)

### 2.1 Namespace

1. Portal de Azure → **Crear un recurso** → busca **Event Hubs** → **Crear**.
2. Completa:
   - **Grupo de recursos:** nuevo → `rg-inventario-examen`
   - **Nombre del espacio de nombres:** `evh-inventario-<tus-iniciales>` (tiene que ser único en todo Azure)
   - **Ubicación:** la más cercana que permita tu suscripción (p. ej. *Brazil South* o *East US*)
   - **Plan de tarifa:** **Standard** ⚠️ *Basic no sirve: no tiene endpoint Kafka.*
   - **Unidades de procesamiento:** 1
3. **Revisar y crear** → **Crear**. Tarda 1–2 minutos.

### 2.2 Los dos event hubs

Dentro del namespace → **+ Centro de eventos** (Event Hub):

| Nombre | Particiones | Retención |
|---|---|---|
| `producto-eventos` | 3 | 24 horas |
| `producto-eventos-dlq` | 1 | 24 horas |

Los nombres tienen que ser **exactamente** esos, porque están en el código. Los *consumer groups* no se crean: con Kafka se crean solos la primera vez que se conecta cada servicio.

### 2.3 Clave de acceso

1. Namespace → **Directivas de acceso compartido** → **+ Agregar**.
2. Nombre: `app-inventario`. Marca **Enviar** y **Escuchar** (no *Administrar*: las apps no necesitan crear ni borrar nada).
3. Ábrela y copia la **Cadena de conexión: clave principal**.

> Esa cadena es una contraseña. No la subas a Git ni la pegues en los `.properties`.

---

## 3. Levantar los servicios contra Azure

**RabbitMQ y el Kafka local NO hacen falta** con este perfil (se puede mostrar en la demo con Docker apagado).

`auth-service` y `category-service` se levantan como siempre (`mvn spring-boot:run`).

En **cada una** de las ventanas de **product-service, inventory-service y report-service**:

```powershell
$env:EVENTHUBS_NAMESPACE = 'evh-inventario-xx'
$env:EVENTHUBS_CONNECTION_STRING = 'Endpoint=sb://evh-inventario-xx.servicebus.windows.net/;SharedAccessKeyName=app-inventario;SharedAccessKey=...'
mvn spring-boot:run "-Dspring-boot.run.profiles=eventhubs"
```

Las comillas en `"-Dspring-boot.run.profiles=eventhubs"` son obligatorias en PowerShell.

> **Truco:** para no repetir las variables en cada ventana, guárdalas una vez para tu usuario y abre ventanas nuevas:
> ```powershell
> [Environment]::SetEnvironmentVariable('EVENTHUBS_NAMESPACE', 'evh-inventario-xx', 'User')
> [Environment]::SetEnvironmentVariable('EVENTHUBS_CONNECTION_STRING', 'Endpoint=sb://...', 'User')
> ```

✅ En el log de cada servicio debe aparecer `The following 1 profile is active: "eventhubs"`.

---

## 4. Demo (mismas pruebas que con RabbitMQ)

```powershell
# 1. Token
$login = Invoke-RestMethod -Method Post http://localhost:8081/api/auth/login -ContentType "application/json" -Body '{"username":"admin","password":"admin123"}'
$h = @{ Authorization = "Bearer $($login.token)" }

# 2. Producto válido: llega a inventario, Kardex y auditoría por Azure
Invoke-RestMethod -Method Post http://localhost:8083/api/productos -Headers $h -ContentType "application/json" -Body '{"codigo":"EH-001","nombre":"Mouse","categoriaId":1,"precio":5000,"stock":10,"stockMinimo":2}'

# 3. Producto inválido (stock 0): inventario lo rechaza y va a producto-eventos-dlq
Invoke-RestMethod -Method Post http://localhost:8083/api/productos -Headers $h -ContentType "application/json" -Body '{"codigo":"EH-002","nombre":"Teclado","categoriaId":1,"precio":8000,"stock":0,"stockMinimo":2}'
```

(Si el código `EH-001` ya existe de un ensayo anterior, usa otro.)

**Qué debe verse (prueba 2, producto válido):**

| Ventana | Línea |
|---|---|
| product-service | `Evento PRODUCTO_CREADO publicado en Azure Event Hubs (producto-eventos, particion N) para producto <id>` |
| inventory-service | `Evento recibido en producto-eventos (Azure Event Hubs, grupo inventario): {...}` y `Inventario procesado: ...` |
| report-service | `Evento recibido en producto-eventos (Azure Event Hubs, grupo kardex)` y `Kardex actualizado: ...` |
| report-service | `Evento recibido en producto-eventos (Azure Event Hubs, grupo auditoria)` y `Auditoria registrada: ...` |

**Qué debe verse (prueba 3, stock 0):**

| Dónde | Qué buscar |
|---|---|
| inventory-service | `[GRAVE] Evento de inventario invalido (productoId=<id>, stock=0). Se envia a producto-eventos-dlq (Azure Event Hubs)` y `Evento de producto-eventos (particion N, offset M) enviado a producto-eventos-dlq`. Puede salir un stack trace: es normal, es la excepción provocada a propósito. |
| report-service | Kardex y auditoría lo procesan normal (no validan el stock), igual que con RabbitMQ |
| Portal → `producto-eventos-dlq` → **Métricas** → *Mensajes entrantes* | Sube en 1. Las métricas tardan 1–3 minutos en aparecer. |

**Para mostrar en el portal:** en la página **Información general** del namespace, los gráficos de *Mensajes entrantes/salientes* muestran el tráfico de la demo.

---

## 5. Plan B: volver a RabbitMQ en 1 minuto

Si Azure falla durante la presentación:

1. `docker compose up -d` en `Backend_tec` (RabbitMQ).
2. Detén product, inventory y report (Ctrl+C) y levántalos **sin perfil**: `mvn spring-boot:run`.

Todo vuelve a funcionar exactamente como en `Implementacion_RabbitMQ_y_Pruebas.md`.

---

## 6. Limitaciones conocidas (para decirlo antes de que lo pregunten)

- Los endpoints de administración `/api/v1/admin/rabbitmq/...` solo funcionan en modo RabbitMQ. En Event Hubs las entidades se crean desde el portal, y las apps no tienen permiso *Administrar* a propósito.
- Event Hubs entrega **al menos una vez**: si un consumidor se reinicia, puede volver a leer algún evento reciente. En este proyecto los consumidores solo registran en el log, así que no afecta.
- Event Hubs no tiene DLQ propia: la DLQ es un event hub más, y la arma el código (`KafkaConfig`).

---

## 7. Después del examen: borrar todo

El plan **Standard cobra por hora aunque no se use** (~US$0,03/h por unidad de procesamiento). Para dejar de pagar:

Portal → **Grupos de recursos** → `rg-inventario-examen` → **Eliminar grupo de recursos**.
