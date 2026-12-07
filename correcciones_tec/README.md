# Correcciones de las evaluaciones parciales – TCY0101-002V

Técnicas de Calidad de Software · Gestor de Inventario · Examen Transversal (07-12-2026)

Equipo: Marco Tassara (líder QA/UAT), Belén Lisboa y Martín Villegas.

Esta carpeta contiene la versión corregida de las tres evaluaciones parciales. Cada informe comienza con una página
de **Control de cambios** que indica qué se modificó, por qué y dónde se ve. El
[informe de arreglos](Informe_Arreglos_Evaluaciones_Parciales_TCY0101.pdf) resume todas las correcciones y responde
punto por punto a la retroalimentación del docente.

## Contenido

| Carpeta / archivo | Contenido |
|---|---|
| [Evaluacion_Parcial_1](Evaluacion_Parcial_1) | Informe corregido (Word y PDF), matriz de trazabilidad y casos de prueba con su ejecución (Excel) |
| [Evaluacion_Parcial_2](Evaluacion_Parcial_2) | Informe de evidencias corregido (Word y PDF) y la carpeta `evidencias` con los reportes de la nueva ejecución |
| [Evaluacion_Parcial_3](Evaluacion_Parcial_3) | Informe de evidencias del UAT actualizado (Word y PDF) |
| [Informe_Arreglos_Evaluaciones_Parciales_TCY0101.pdf](Informe_Arreglos_Evaluaciones_Parciales_TCY0101.pdf) | Informe de arreglos solicitado por la pauta del examen |

## Retroalimentación atendida

### Evaluación Parcial 1

| N.º | Retroalimentación | Corrección |
|---|---|---|
| F-1 | Faltan las columnas RNF09 y RNF10 en la matriz | La matriz cubre los 34 requisitos (RF01–RF24 y RNF01–RNF10) |
| F-2 | El alcance del plan dice «RNF01-RNF08» | El alcance declara RF01–RF24 y RNF01–RNF10 |
| F-3 | RNF05 repite RF03/RF04 | RNF05 se reescribió como «resistencia a la manipulación de credenciales», con métricas propias |
| F-4 | Falta «Realizado por» en cada sección | Cada sección indica su autor |

### Evaluación Parcial 2

| N.º | Retroalimentación | Corrección |
|---|---|---|
| F-1 | Faltó mayor detalle | Cada ficha agrega un análisis por componente, el contraste esperado/obtenido, la interpretación, los hallazgos y nuevas figuras de evidencia |
| F-2 | No se analizaron todos los componentes | El 07-12-2026 se ejecutaron las pruebas sobre los 6 componentes de la v2.2 (frontend y 5 microservicios) |

Resultados de la nueva ejecución (v2.2):

- Selenium: 38/38 casos aprobados en las 8 pantallas.
- JUnit: 266 pruebas en los 5 servicios, 0 fallas, 100 % de cobertura de líneas y ramas (JaCoCo). Integración: 16/16.
- OWASP ZAP: los 5 microservicios con 0 alertas Altas, Medias o Bajas; el frontend con 0 Altas, 2 Medias y 3 Bajas.
- k6 (25 usuarios sobre los 5 servicios): 4.151 peticiones, 0 % de errores, p95 global de 71,6 ms.
- SonarQube del frontend: Quality Gate aprobado, 2 bugs y 15 code smells (hallazgos FRONT-01 a FRONT-03).

### Evaluación Parcial 3

No hubo observaciones de fondo. La versión corregida agrega la sección TCY0101-002V, el Ciclo 4 del UAT (31/31 sobre la
v2.2), la reevaluación del cuestionario de usabilidad (46/54) y el estado final de las 17 medidas correctivas.

## Evidencia de la Evaluación Parcial 2

| Carpeta | Contenido |
|---|---|
| `evidencias/zap` | Reportes HTML y JSON de OWASP ZAP y la salida de consola de cada componente |
| `evidencias/k6` | Resumen JSON y salida de consola de la prueba de carga ([script](../pruebas-rendimiento/k6/k6_carga_todos_los_servicios.js)) |
| `evidencias/sonarqube_frontend` | Medidas, issues y métricas por archivo exportadas de SonarQube |
| `evidencias/jacoco` | Cobertura JaCoCo por servicio (CSV) |
| `evidencias/consolas` | Salida de consola de JUnit, Selenium y las pruebas de integración |
| `evidencias/capturas` | Capturas usadas como figuras en el informe |
