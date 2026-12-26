# Plan de cierre de Sonrisa (2026-12-26)

Alcance: todo lo pendiente **excepto WhatsApp (M17)**, aplazado hasta configurar Meta. Los avisos deben quedar apagados en el servidor. Estado por módulo: `pruebas-funcionales/COMPLEMENTO_PRUEBAS_2026-12-26.md`.

## 1. Commits

Rama `feat/documents-professional-link`, con 108 commits que no están en `origin/main`.

### Capturas: fuera de Git

| Carpeta | Archivos | Peso |
|---|---|---|
| `docs/ux/capturas-*` | ~2.060 | ~97 MB |
| `docs/pruebas-funcionales/evidencias` | 102 | 11 MB |
| `docs/seguridad/capturas` | 7 | 0,1 MB |

El repositorio pesa unos 5 MB; incluirlas lo multiplicaría y el historial no se puede adelgazar sin reescribirlo. Se ignoran en `.gitignore`, se conservan en disco y se copian a un almacenamiento privado. Consecuencia: los enlaces a capturas en los informes no abrirán desde el remoto.

### Orden propuesto

| # | Commit | Contenido |
|---|---|---|
| 1 | `chore: ignore local screenshot evidence` | `.gitignore` |
| 2 | `fix(clinical): keep the reason of a cancelled treatment plan` | Backend `clinical`, `plans`, V31 y sus pruebas |
| 3 | `fix(odontogram): do not report missing records as no findings` | 5 archivos de `odontogram` |
| 4 | `fix(agenda): keep patient identity and create appointments idempotently` | Agenda (frontend y backend), navegación, avisos, V32 y pruebas (unas 2.900 líneas) |
| 5 | `docs: add functional test reports and closure plan` | Informes `.md`, `odd/tasks` |

El commit 4 junta dos correcciones porque comparten los mismos archivos. Los mensajes no llevan atribución a IA. Antes de cada commit se comprueba que no entren capturas ni secretos.

Después: subir la rama (copia remota), confirmar que el repositorio de GitHub es privado y abrir el PR hacia `main` cuando pasen las pruebas.

## 2. Pasos hasta la entrega

| Fase | Trabajo | Termina cuando |
|---|---|---|
| A. Asegurar | Commits, copia remota, copia de las capturas | El código está fuera de este equipo |
| B. Pruebas | Investigar las 68 pruebas del backend que fallan (causa aún desconocida) | `./mvnw verify` termina sin fallas |
| C. Defectos | D-M03-02, D-M03-03, D-M06-01, D-M06-03, M13 (lectura de PDF), D-M16-01, defectos menores | Cada uno con prueba |
| D. Funciones faltantes | Alta y restablecimiento del odontólogo (M16), horarios y datos del consultorio (M15), recuperación de acceso (M01), avisos del panel (M02), asentimiento del menor, pantalla de auditoría | Cada función probada o aplazada por escrito |
| E. Despliegue | HTTPS, secretos fuera del código, roles de base separados, V31 y V32, respaldo automático y restauración probada, reversión | Restauración verificada en el servidor |
| F. Aceptación | Recorrido en el servidor con los tres roles, escritorio y móvil; formatos reales; firma del consultorio | Acta firmada |

## 3. Decisiones del consultorio

- ¿Se permiten citas en fecha pasada? ¿Cuál es el horario?
- Odontograma: símbolos, corona sobre conductos y registros en piezas ausentes.
- Formatos de consentimiento aprobados (11 no caben en su área de firma).
- ¿La cita pasa sola a «Completada» al cerrar la atención?
- Cómo recupera el acceso el odontólogo.
- Qué funciones de la fase D pueden quedar para después.
- Validación de los requisitos v1.1 y revisión legal del manejo de datos de salud.

## Datos que faltan del servidor

Sistema operativo, proveedor, dominio y forma de acceso.
