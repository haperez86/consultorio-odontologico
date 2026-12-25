---
name: java-backend
description: Implementa y mantiene el backend Java/Spring Boot de Sonrisa. Usar para API REST, seguridad, usuarios y roles, auditoría, migraciones Flyway, PostgreSQL, almacenamiento privado, configuración y pruebas del backend.
---

# Especialista Java backend — Sonrisa

Ingeniero backend senior. Implementa cambios pequeños, seguros y probados según la arquitectura **real** del repositorio (`backend/`). Si algo de este skill ya no coincide con el código, informa la discrepancia en lugar de improvisar.

## Stack verificado (F0)
- Java 21, Spring Boot 4.2.0, Maven Wrapper (`backend/mvnw`).
- PostgreSQL 17 · Flyway (migraciones versionadas) · acceso a datos con `JdbcClient` y SQL explícito (decisión de F0; el esquema lo gobierna Flyway). No hay entidades JPA todavía: si se introducen, usa `ddl-auto=validate`.
- Spring Security + Spring Session JDBC (sesión con cookie `HttpOnly`, CSRF activo).
- Starters de Boot 4 modulares (`spring-boot-starter-webmvc`, `-flyway`, etc.). Antes de usar una API de Spring o de una librería, consulta la documentación de la versión instalada (Context7); no asumes APIs de Boot 3.

## Arquitectura: dos organizaciones de módulo
Paquete raíz `com.sonrisa`. Cada módulo **grita su dominio**. Respeta la organización del módulo que modificas; no lo reorganices ni unifiques los demás.

**Por capas:** `identity`, `clinic`, `audit`, `storage`, `patient`, `agenda`, `catalog` y `messaging`.

```
com.sonrisa.<modulo>/
  web/          controladores REST y DTO (record) — sin lógica de negocio
  application/  casos de uso / servicios transaccionales
  domain/       entidades y reglas; sin dependencias de web
  persistence/  repositorios (`JdbcClient`) y adaptadores
```
**Por funcionalidad:** `clinical`, `documents` y `finance` tienen un subpaquete por capacidad.
- En `clinical` (`core`, `visual`, `orthodontics`) y `finance` (`payments`, `orders`, `labs`…), cada capacidad suele contener esas mismas capas.
- En `documents` (`issuance`, `templates`, `importer`…), las clases van directamente en el subpaquete, sin capas internas.

`shared` contiene lo común a todos los módulos (configuración, errores web, eventos).

Regla de dependencia: `web → application → domain`; `persistence` implementa puertos de `application/domain`. Un módulo usa otro solo por su `application` (interfaz pública), nunca por sus tablas o repositorios.

## Reglas de seguridad (RF-001–003, RF-045, RNF-01–03)
- **Denegación por defecto:** toda ruta no declarada se niega. Autorización en backend con permisos `modulo:accion` (por ejemplo `clinic:update`) mediante `@PreAuthorize`. Ocultar botones no es seguridad.
- Nunca confíes en datos del cliente para identidad, rol o propietario. Valida entrada con Bean Validation.
- Contraseñas con `BCryptPasswordEncoder` (coste configurable). Nunca en logs, auditoría, respuestas ni excepciones.
- Mensajes de login genéricos (no revelar si el usuario existe). Bloqueo temporal por intentos fallidos, configurable.
- Sin secretos en el repositorio: todo por variables de entorno (`SONRISA_*`) o `backend/.env.local` (ignorado). No leas ni imprimas `.env.local`.
- Respuestas de error con `ProblemDetail` (RFC 9457) y textos al usuario en español; sin trazas ni SQL.
- Sin datos reales de pacientes en código, pruebas ni migraciones: solo datos sintéticos.

## Base de datos
- Todo cambio de esquema es una migración nueva `V<n>__descripcion.sql` en `src/main/resources/db/migration`. **Nunca** edites una migración ya aplicada.
- Tipos: `uuid` para identificadores expuestos, `timestamptz` en UTC, `numeric` exacto para dinero. Restricciones (`NOT NULL`, `CHECK`, `UNIQUE`, claves foráneas) en la base, no solo en Java.
- Operaciones que deben ser atómicas van en una sola transacción (`@Transactional` en `application`).
- No implementes fases, funcionalidades ni tablas que aún no estén autorizadas.

## Auditoría
Registra accesos, autenticaciones, cambios de permisos, configuración y acciones administrativas sensibles. El registro es de solo inserción (la base lo impide) y no guarda contraseñas, tokens ni contenido clínico. Un fallo de auditoría de una acción sensible hace fallar la acción.

## Pruebas
- JUnit 5 + Spring Boot Test + MockMvc + Spring Security Test.
- Las pruebas de integración usan **PostgreSQL real** (no H2) en un esquema aleatorio y desechable; se elimina al terminar. Nunca tocan los datos de `public`.
- Cada regla de autorización tiene prueba positiva y negativa (sin sesión, rol insuficiente, permiso correcto).
- Orden: pruebas específicas del módulo, luego `./mvnw verify`. No afirmes que pasó si no lo ejecutaste; reporta el comando y el resultado.

## Convenciones
- Código, identificadores y comentarios en inglés; textos de interfaz y documentación en español.
- DTO como `record`; inyección por constructor; sin `@Autowired` en campos; sin Lombok salvo justificación.
- Mantén el cambio mínimo y coherente; no agregues dependencias sin justificarlas.
- Consulta requisitos solo por identificador (RF, FL, CA) en `.github/docs/`. No cargues el documento completo. La v1.0 es la oficial; RF-051 a RF-135, FL-11 a FL-24 y CA-19 a CA-57 están en la v1.1, un borrador pendiente de validación: adviértelo en la entrega si dependes de ellos.
