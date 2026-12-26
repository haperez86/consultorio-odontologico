# Plan de pruebas funcionales de Sonrisa

Inicio: 2026-12-25. Rama `feat/documents-professional-link`, HEAD `b17224d`.

## Alcance
Validar los 18 módulos desde la interfaz contra el backend real, con los roles ADMIN, DENTIST y ASSISTANT. No se corrigen defectos en esta ronda. No es una validación clínica ni una aprobación para producción.

## Ambiente
| Elemento | Valor |
|---|---|
| Frontend | `ng serve` en `http://localhost:4200`, iniciado por el usuario |
| Backend | `spring-boot:run`, perfil `local`, puerto 8080, iniciado por el usuario |
| Base de datos | PostgreSQL local, puerto 5432. Nombre de la base no verificado (no se leen archivos `.env`); las cuentas son `@consultorio.test` y los pacientes previos son de prueba |
| Navegador | Edge del usuario, conectado con la extensión de Playwright (CLI 0.1.27). Las primeras pruebas sin sesión usaron Chrome |

La persistencia se comprueba recargando la pantalla y consultando la API. No hay acceso directo a PostgreSQL sin credenciales.

## Datos sintéticos
Todo registro nuevo lleva el prefijo `QA-FUNC-SONRISA-`. Los correos usan `@example.invalid`. No se borran ni modifican datos previos. Sin envíos externos.

## Criterios de aceptación
- **APROBADO E2E REAL:** interfaz, backend y persistencia verificados, con permisos e identidad del paciente cuando correspondan, sin defectos P0 o P1 abiertos.
- **APROBADO API + POSTGRESQL:** API y persistencia verificadas sin recorrido completo por interfaz.
- Otros estados: SOLO FRONTEND SIMULADO, PARCIAL, FALLIDO, BLOQUEADO y NO PROBADO.

## Secuencia
M01 Autenticación, M02 Panel, M03 Agenda, M04 Pacientes, M05 Historia clínica, M06 Odontograma, M07 Hallazgos y diagnósticos, M08 Planes, M09 Atenciones, M10 Documentos, M11 Consentimientos, M12 Firmas, M13 PDF, M14 Finanzas, M15 Configuración, M16 Usuarios y permisos, M17 WhatsApp, M18 Sesiones.

El orden puede alterarse si un módulo necesita datos de otro (por ejemplo, Pacientes antes de Agenda).
