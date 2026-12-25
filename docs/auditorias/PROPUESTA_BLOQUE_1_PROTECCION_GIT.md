# Bloque 1: propuesta de protección del código

Fecha: 2026-12-24. Este documento es solo una propuesta. **El proyecto todavía no está protegido:** no se creó ningún commit, no se subió nada y no existe una copia nueva.

## Resumen

- **68 commits** locales no están en ninguna referencia remota conocida. Los 87 informados eran otra medida (sección 2).
- **2504 archivos** tienen cambios que no están en ningún commit: 173 modificados y 2331 nuevos.
- Se proponen **16 commits**: 14 necesarios y 2 opcionales, con capturas.
- El orden se ensayó en una copia aislada fuera del repositorio. Cada paso del código compila y pasa sus pruebas sin base de datos.
- Antes de subir hay que confirmar que el repositorio de GitHub es privado. No se verificó.

## 1. Estado inicial de Git

| Dato | Valor |
|---|---|
| Rama | `feat/documents-professional-link` |
| HEAD | `bfea90225624f0940c75908c0107a2607f738eed` |
| Upstream de la rama | **No tiene** |
| Modificados | 173 (+6843 / −2633 líneas) |
| Sin seguimiento | 2331 |
| Eliminados / preparados / en stash | 0 / 0 / 0 |
| Entradas de `git status --short` | 247; agrupa carpetas nuevas, por eso es menor que 2504 |
| Remoto | `origin`, en GitHub |
| Última consulta conocida al remoto | 2026-12-11, según la fecha de `FETCH_HEAD` |

No se ejecutó `git fetch`. Toda comparación con el remoto depende de las últimas referencias guardadas en este equipo.

La auditoría de cierre partió de 2503 archivos. La diferencia es su propio informe, `AUDITORIA_CIERRE_PROYECTO.md`.

**Otras ramas locales.** `feat/fase-1-pacientes-agenda`, `feat/fase-2-historia-clinica`, `feat/fase-3-documentos-firmas` y `fix/redisenio-documentos-fidelidad` no están en el remoto, pero todos sus commits forman parte de la rama actual. No contienen trabajo adicional.

## 2. Qué significan los 87 commits

| Medida | Cantidad |
|---|---|
| Commits de esta rama que no están en `main` ni en `origin/main` | **87** |
| De ellos, ya presentes en `origin/feat/fase-0-base-tecnica` | 19 |
| **Commits que no están en ninguna referencia remota conocida** | **68** |

La cifra de 87 es correcta como distancia respecto de `main`, pero no como «pendientes de subir». `AUDITORIA_CIERRE_PROYECTO.md` la presenta así y debe corregirse cuando se autorice modificarlo.

Como la rama no tiene upstream, no existe un «pendiente de subir» propio de ella; por eso se compara contra todas las referencias remotas.

**Los 87 commits no incluyen ninguno de los 2504 archivos con cambios locales.** Son dos conjuntos distintos: F1, F2, la protección de sesión y R0 a R5.4-A2 no están en ningún commit.

### Commits de la rama

☁ indica que el commit está en el remoto conocido. Cada commit depende del anterior, porque la historia es lineal. La última columna muestra con qué commits anteriores comparte archivos. La etapa es una deducción a partir del mensaje y los archivos. La lista de archivos de cada commit está en el anexo A.

| N.º | Commit | Fecha | Archivos | Mensaje | Funcionalidad / etapa | Toca archivos creados o cambiados en |
|---|---|---|---|---|---|---|
| 1 | `00cca12` ☁ | 2026-12-10 | 1 | chore: remove github pages deployment workflow | Configuración inicial / Previa a F0 | — |
| 2 | `ac2a256` ☁ | 2026-12-10 | 2 | docs: add Sonrisa functional specifications | Configuración inicial / Previa a F0 | — |
| 3 | `8e26247` ☁ | 2026-12-10 | 6 | chore: configure Sonrisa agents and skills | Configuración inicial / Previa a F0 | — |
| 4 | `b4e0c06` ☁ | 2026-12-10 | 1 | docs: add agent installation instructions | Configuración inicial / Previa a F0 | — |
| 5 | `a4b6638` ☁ | 2026-12-11 | 1 | chore: protect private inputs and local artifacts in gitignore | Base técnica / Fase 0 | 8e26247 |
| 6 | `101f7d9` ☁ | 2026-12-11 | 5 | docs: add phase 0 tracking and java-backend skill | Base técnica / Fase 0 | — |
| 7 | `103e955` ☁ | 2026-12-11 | 16 | build(backend): add Spring Boot skeleton and shared web layer | Base técnica / Fase 0 | — |
| 8 | `8ae380e` ☁ | 2026-12-11 | 7 | feat(audit): add append-only audit trail | Base técnica / Fase 0 | — |
| 9 | `cb8ff39` ☁ | 2026-12-11 | 33 | feat(identity): add session authentication, roles and user administration | Base técnica / Fase 0 | — |
| 10 | `c042d56` ☁ | 2026-12-11 | 9 | feat(clinic): add clinic configuration and professionals | Base técnica / Fase 0 | — |
| 11 | `4e6fbf9` ☁ | 2026-12-11 | 22 | feat(storage): add private file storage with integrity checks | Base técnica / Fase 0 | — |
| 12 | `c42a087` ☁ | 2026-12-11 | 1 | feat(db): grant minimal runtime privileges | Base técnica / Fase 0 | — |
| 13 | `2d1d8e4` ☁ | 2026-12-11 | 9 | test(backend): add integration tests for auth, authorization and audit | Base técnica / Fase 0 | — |
| 14 | `7a1bdde` ☁ | 2026-12-11 | 10 | build(frontend): add Angular workspace configuration | Base técnica / Fase 0 | — |
| 15 | `e2a14bb` ☁ | 2026-12-11 | 31 | feat(frontend): add session handling, guards and login flow | Base técnica / Fase 0 | — |
| 16 | `612243b` ☁ | 2026-12-11 | 4 | feat(ops): add backup and restore verification scripts | Base técnica / Fase 0 | — |
| 17 | `3a123cb` ☁ | 2026-12-11 | 5 | docs(ops): add prepared PostgreSQL role separation scripts | Base técnica / Fase 0 | — |
| 18 | `ac49a4c` ☁ | 2026-12-11 | 1 | ci: add GitHub Actions build and test workflow | Base técnica / Fase 0 | — |
| 19 | `deff4f5` ☁ | 2026-12-11 | 2 | docs: add root and backend technical documentation | Base técnica / Fase 0 | — |
| 20 | `34fe88b` | 2026-12-11 | 156 | feat(fase-1): pacientes, servicios y agenda | Pacientes, servicios y agenda / Fase 1 | e2a14bb, c042d56, 8e26247, 2d1d8e4 y 2 más |
| 21 | `67b3881` | 2026-12-11 | 110 | feat(fase-2): historia clinica odontologica | Historia clínica / Fase 2 | 34fe88b |
| 22 | `dda3e6d` | 2026-12-12 | 103 | feat(fase-3): documentos y firmas | Documentos y firmas / Fase 3 | 67b3881, 4e6fbf9, 103e955, 34fe88b y 1 más |
| 23 | `b19c8c7` | 2026-12-13 | 58 | feat(documents): preserve DOCX fidelity and signatures | Documentos y firmas / Fase 3 | dda3e6d, cb8ff39 |
| 24 | `b415d0e` | 2026-12-14 | 3 | feat(clinic): prevent duplicate active professional licenses | Profesionales / Fase 3 | 34fe88b |
| 25 | `859e2a9` | 2026-12-14 | 21 | feat(documents): link issuance to verified clinic professionals | Documentos / Documentos V16 a V23 | b19c8c7, dda3e6d |
| 26 | `fbad122` | 2026-12-15 | 13 | feat(clinical): assign a permanent clinical record number (V17) | Número de historia / Documentos V17 | 67b3881 |
| 27 | `e0360c6` | 2026-12-15 | 2 | feat(documents): add immutable template fidelity assets schema (V18) | Documentos / Documentos V16 a V23 | — |
| 28 | `d88140a` | 2026-12-15 | 2 | feat(documents): add the registered filled copy schema (V19) | Documentos / Documentos V16 a V23 | — |
| 29 | `9dd3f41` | 2026-12-15 | 22 | feat(documents): template fidelity assets, clinical selections and signer areas | Documentos / Documentos V16 a V23 | b19c8c7, dda3e6d, 859e2a9 |
| 30 | `6c94665` | 2026-12-15 | 17 | feat(documents): wire issuance to clinical numbers, fidelity, selections and filled copy | Documentos / Documentos V16 a V23 | b19c8c7, 859e2a9 |
| 31 | `106a643` | 2026-12-15 | 6 | feat(documents): validate legal representative validity before signing (V21) | Documentos / Documentos V16 a V23 | 6c94665, 9dd3f41 |
| 32 | `050a5ba` | 2026-12-15 | 9 | feat(professionals): add the professionals screen and its navigation entry (H-02) | Profesionales / Documentos V16 | dda3e6d, 67b3881 |
| 33 | `0cbdeed` | 2026-12-15 | 15 | feat(documents): frontend for selections, fidelity review and filled copy | Documentos / Documentos V16 a V23 | dda3e6d, b19c8c7 |
| 34 | `9869ae2` | 2026-12-15 | 6 | feat(documents): show and enforce legal representative validity in the UI (V21) | Documentos / Documentos V16 a V23 | 0cbdeed, dda3e6d |
| 35 | `9dfe6f0` | 2026-12-15 | 11 | docs(documents): record validation indexes and decisions for V16-V21 | Documentos / Documentos V16 a V23 | b19c8c7 |
| 36 | `6b1289a` | 2026-12-15 | 1 | chore(git): exclude local document evidence | Documentos / Documentos V16 a V23 | a4b6638 |
| 37 | `7d50f66` | 2026-12-15 | 1 | chore(tools): add reusable PDF comparison utility | Documentos / Documentos V16 a V23 | — |
| 38 | `15ebf2b` | 2026-12-15 | 27 | feat(documents): implement professional approval before signing | Documentos / Documentos V16 a V23 | b19c8c7, 9869ae2, 106a643, 6c94665 y 4 más |
| 39 | `90f5a78` | 2026-12-15 | 29 | feat(documents): integrate documents with clinical records and treatment plans | Documentos / Documentos V16 a V23 | 15ebf2b, 67b3881, 106a643, dda3e6d y 3 más |
| 40 | `6820434` | 2026-12-15 | 4 | feat(db): add V20 orthodontic clinical values migration | Ortodoncia / Documentos V20 | d88140a |
| 41 | `485caf4` | 2026-12-15 | 13 | feat(clinical): add orthodontic values with provenance and individual confirmation | Ortodoncia / Documentos V20 | 90f5a78, dda3e6d |
| 42 | `441a601` | 2026-12-15 | 8 | feat(documents): freeze orthodontic values at issue and add them to the V22 fingerprint | Ortodoncia / Documentos V20 | 90f5a78, 15ebf2b, 6c94665 |
| 43 | `aafe496` | 2026-12-15 | 15 | feat(frontend): add orthodontics tab and frozen values in the document detail | Ortodoncia / Documentos V20 | 90f5a78, 15ebf2b, 0cbdeed |
| 44 | `9aa7ecd` | 2026-12-15 | 1 | test(frontend): stabilize version-review spec by waiting on the FileReader | Documentos / Documentos V16 a V23 | 0cbdeed |
| 45 | `f4f0d67` | 2026-12-15 | 4 | docs(v20): add technical preparation, task log and evidence index | Ortodoncia / Documentos V20 | — |
| 46 | `a5a2910` | 2026-12-16 | 19 | feat(finance): add shared conventions, money handling, audit events and settings | Finanzas / Módulo financiero | 485caf4, dda3e6d |
| 47 | `71e290b` | 2026-12-16 | 48 | feat(finance): add tariffs with history, service categories, work orders and shared finance contracts | Finanzas / Módulo financiero | 34fe88b, 6820434 |
| 48 | `380d1d8` | 2026-12-16 | 27 | feat(finance): add payments, allocations, reversals, refunds, cash ledger and balance verification | Finanzas / Módulo financiero | dda3e6d, 67b3881 |
| 49 | `8ded766` | 2026-12-16 | 16 | feat(finance): add expenses and expense categories | Finanzas / Módulo financiero | — |
| 50 | `0eca370` | 2026-12-16 | 25 | feat(finance): add laboratories, lab orders and lab payments | Finanzas / Módulo financiero | — |
| 51 | `ca060df` | 2026-12-16 | 24 | feat(finance): add management reports with Excel export, routes and menu | Finanzas / Módulo financiero | 859e2a9, 050a5ba, 34fe88b |
| 52 | `688a301` | 2026-12-16 | 12 | feat(ui): add design system with Inter typography, tokens and shared components | Sistema visual previo / Anterior a R0 | 34fe88b, dda3e6d, 050a5ba |
| 53 | `4ac7f11` | 2026-12-16 | 38 | feat(ui): redesign screens with responsive layouts and accessibility fixes | Sistema visual previo / Anterior a R0 | 34fe88b, 67b3881, 90f5a78, 0cbdeed y 8 más |
| 54 | `4d0ea92` | 2026-12-16 | 3 | feat(ui): redesign main panel with compact sidebar, KPIs and user menu | Sistema visual previo / Anterior a R0 | 4ac7f11, 688a301 |
| 55 | `e595eca` | 2026-12-16 | 6 | feat(ui): redesign professionals, document templates and services screens | Sistema visual previo / Anterior a R0 | dda3e6d, 050a5ba, 71e290b, 4ac7f11 |
| 56 | `0ee3bd1` | 2026-12-16 | 1 | test(identity): add role matrix for user, role, professional and link administration | Usuarios y roles / Administración | — |
| 57 | `56ca36f` | 2026-12-16 | 9 | feat(admin): add user and role administration with professional link visibility | Usuarios y roles / Administración | ca060df |
| 58 | `fe53c51` | 2026-12-17 | 44 | feat(messaging): add WhatsApp phase 1 outbox infrastructure with simulated provider | WhatsApp / Mensajería | a5a2910, 34fe88b, ca060df, 56ca36f |
| 59 | `ddcf592` | 2026-12-17 | 2 | fix(agenda): report a deadlock on overlapping reservations as slot taken | Agenda / Agenda | fe53c51 |
| 60 | `25fd2f1` | 2026-12-17 | 9 | fix(documents): distinguish inline viewing from download of PDFs | Documentos / Documentos V16 a V23 | aafe496, 90f5a78, fe53c51, 6c94665 y 2 más |
| 61 | `2796229` | 2026-12-17 | 2 | fix(documents): show the review gate as met on signed documents | Documentos / Documentos V16 a V23 | 441a601, 15ebf2b |
| 62 | `0f473e0` | 2026-12-17 | 1 | docs(audit): add document module closure report | Documentos / Documentos V16 a V23 | — |
| 63 | `2d4dc91` | 2026-12-17 | 2 | docs(audit): add complete dental document catalog and inventory | Documentos / Documentos V16 a V23 | — |
| 64 | `2374e57` | 2026-12-17 | 5 | feat(documents): assess signature areas without throwing and flag unmeasurable ones for manual review | Documentos / Documentos V16 a V23 | 9dd3f41 |
| 65 | `4734b0b` | 2026-12-17 | 17 | feat(documents): classify imported fields, signers, dates and selections; keep field keys stable across versions | Documentos / Documentos V16 a V23 | dda3e6d, 90f5a78, b19c8c7, 15ebf2b y 1 más |
| 66 | `8fd1668` | 2026-12-17 | 12 | feat(documents): show the importer review in the template version screen | Documentos / Documentos V16 a V23 | 4ac7f11, 9dd3f41, 4734b0b, aafe496 y 3 más |
| 67 | `3755bd0` | 2026-12-17 | 1 | docs(audit): document the importer improvement and stabilization phases | Documentos / Documentos V16 a V23 | — |
| 68 | `b049ce3` | 2026-12-17 | 1 | docs(audit): add functional validation report for documents module | Documentos / Documentos V16 a V23 | — |
| 69 | `443dfa9` | 2026-12-17 | 25 | feat(messaging): integrate Meta Cloud API provider and secure webhooks | WhatsApp / Mensajería | fe53c51, 34fe88b |
| 70 | `702b113` | 2026-12-17 | 4 | feat(messaging): add Meta connection and template management controls | WhatsApp / Mensajería | fe53c51 |
| 71 | `3f311e4` | 2026-12-17 | 2 | docs(messaging): document Meta Cloud API integration and setup | WhatsApp / Mensajería | — |
| 72 | `ccea030` | 2026-12-17 | 2 | docs(messaging): document Meta Cloud API readiness and setup checklist | WhatsApp / Mensajería | 3f311e4 |
| 73 | `8e16a12` | 2026-12-17 | 16 | feat(messaging): harden Meta correlation and webhook handling | WhatsApp / Mensajería | 443dfa9, fe53c51, 702b113 |
| 74 | `4ff976c` | 2026-12-17 | 6 | feat(messaging): require explicit confirmation for uncertain retries | WhatsApp / Mensajería | 8e16a12, 702b113, fe53c51 |
| 75 | `f987f09` | 2026-12-17 | 3 | docs(messaging): document WhatsApp phase 2.2 hardening | WhatsApp / Mensajería | 3f311e4, ccea030 |
| 76 | `5c2031c` | 2026-12-18 | 8 | feat(messaging): show effective messaging switches on the WhatsApp screen | WhatsApp / Mensajería | 4ff976c, fe53c51, 8e16a12 |
| 77 | `08b2c36` | 2026-12-18 | 1 | docs(messaging): record V29 application and effective configuration validation | WhatsApp / Mensajería | f987f09 |
| 78 | `418c081` | 2026-12-21 | 2 | test(backend): stop the full suite from exhausting PostgreSQL connections | Pruebas del backend / Transversal | cb8ff39, 103e955 |
| 79 | `6bf1446` | 2026-12-21 | 12 | feat(agenda): record the patient's WhatsApp confirmation separately from the appointment status (V30) | WhatsApp / Mensajería | ddcf592, 34fe88b, 25fd2f1, 4ff976c |
| 80 | `158a77f` | 2026-12-21 | 11 | feat(messaging): send confirmation requests with quick-reply buttons | WhatsApp / Mensajería | 8e16a12, fe53c51, 5c2031c, 443dfa9 |
| 81 | `1a0304a` | 2026-12-21 | 2 | feat(messaging): apply button replies to the confirmation request | WhatsApp / Mensajería | 8e16a12 |
| 82 | `2914a8b` | 2026-12-21 | 6 | feat(messaging): schedule confirmation reminders without duplicating the legacy simulation | WhatsApp / Mensajería | 34fe88b, fe53c51 |
| 83 | `7cb1bf3` | 2026-12-21 | 7 | feat(agenda): show the patient's confirmation next to the appointment status | Agenda / Agenda | 34fe88b, 4ac7f11 |
| 84 | `14df7cf` | 2026-12-21 | 3 | feat(messaging): configure the additional reminder, response window and no-response action | WhatsApp / Mensajería | 5c2031c, fe53c51 |
| 85 | `6224204` | 2026-12-21 | 2 | docs(messaging): document WhatsApp confirmation and rejection of appointments | WhatsApp / Mensajería | — |
| 86 | `2f67516` | 2026-12-21 | 1 | docs(messaging): update Meta connection guide for V30 | WhatsApp / Mensajería | — |
| 87 | `bfea902` | 2026-12-22 | 1 | docs(messaging): document Meta V30 template validation | WhatsApp / Mensajería | 2f67516 |


## 3. Inventario de cambios locales

| Tipo | Cantidad | Contenido |
|---|---|---|
| Modificados | 173 | Frontend 152, backend 13 (incluye su README), configuración de Claude Code e instalación 7, documentación 1 |
| Nuevos: imágenes de captura | 2068 | 98 MB |
| Nuevos: resto | 263 | Taste Skill 165, frontend 56, documentación 23, backend 16, agentes 2, consulta SQL 1 |
| Eliminados | 0 | |
| Preparados | 0 | |

**Ignorados relevantes** (no aparecen en los conteos anteriores ni entrarán en Git): `backend/.env.local`, `backend/var/` (almacenamiento privado, 11 MB), `backups/`, evidencias locales de `docs/evidencias/`, `odd/capturas/`, cuatro archivos originales del consultorio en la raíz y carpetas generadas (`target`, `dist`, `node_modules`, `.angular`). Solo se listaron sus nombres; no se abrieron.

## 4. Clasificación por módulos

Cada archivo se cuenta una sola vez, en su área principal. Se añadieron dos áreas que la lista solicitada no contemplaba.

| Área | Modificados | Nuevos | Commits |
|---|---|---|---|
| 1. Sistema visual y diseño | 8 | 4 | C05 |
| 2. Estructura y navegación | 7 | 4 | C05, C06, C07 |
| 3. Panel | 3 | 1 | C09 |
| 4. Agenda | 14 | 5 | C07, C08 |
| 5. Pacientes | 12 | 5 | C10 |
| 6. Historia clínica | 11 | 4 | C07, C13 |
| 7. Odontograma | 4 | 0 | C13 |
| 8. Hallazgos y diagnósticos | 3 | 0 | C13 |
| 9. Planes de tratamiento | 5 | 0 | C13 |
| 10. Atenciones y procedimientos | 4 | 1 | C13 |
| 11. Documentos clínicos | 24 | 4 | C12 |
| 12. Consentimientos y firmas | 3 | 1 | C03 |
| 13. Seguridad y sesiones | 7 | 3 | C07 |
| 14. Usuarios y permisos | 4 | 0 | C04, C05 |
| 15. Backend (almacenamiento) | 2 | 0 | C03 |
| 16. Base de datos y migraciones | 0 | 0 | — |
| 17. Infraestructura | 0 | 1 | C04 |
| 18. Integraciones (WhatsApp) | 4 | 0 | C05 |
| 19. Pruebas | 17 | 40 | C03, C04, C06, C07, C08, C09, C10, C12, C13 |
| 20. Documentación | 2 | 23 | C04, C05, C07, C08, C09, C10, C12, C13, C14 |
| 21. Capturas y evidencias | 0 | 2068 | C15, C16 |
| 22. Configuración y otros | 10 | 167 | C01, C02, C03, C07 |
| 23. Finanzas (añadida) | 25 | 0 | C11 |
| 24. Servicios y profesionales (añadida) | 4 | 0 | C05 |
| **Total** | **173** | **2331** | |

El área 16 está en cero porque **no hay migraciones modificadas ni nuevas**. De V1 a V30, todas están en commits.

### Archivos que afectan varios módulos

| Archivo | Fases mezcladas | Decisión |
|---|---|---|
| `frontend/src/styles.scss` | R0 a R5.4 | Entero en C05 |
| `shell.component.*` | R1, sesión, R4.2 y R5.4-A2 | Entero en C07 |
| `app.config.ts`, `app.routes.ts` | R4.2 y R5.3 | Enteros en C06 |
| `clinical-errors.ts`, `clinical-writes.service.ts`, `clinical-notices.component.ts` | R5.4-A2, usados por el menú | C07 |
| `appointment-origin.service.ts` | Agenda y sesión | C07 |
| `document-detail.page.*`, `document.models.ts`, `documents-api.service.ts` | F1, R5.1 y R5.2 | Enteros en C12 |
| `clinical-record.page.*`, `odontogram-section.*`, `plans-section.*` y otros de historia | R5.3, R5.4-A y R5.4-A2 | Enteros en C13 |
| `patient-identity.spec.ts` | Pacientes, documentos, finanzas e historia | C13, cuando existe todo lo que prueba |
| `CLAUDE.md`, `.gitignore` | Normalización y Taste Skill | Enteros en C02 |
| `backend/README.md` | F1 y F2 | Entero en C04 |

Ningún archivo aparece en dos commits. Separarlos por fase obligaría a reconstruir a mano versiones que nunca se guardaron ni se probaron.

## 5. Propuesta detallada de commits

| Orden | Commit propuesto | Archivos | Objetivo | Dependencias | Riesgo |
|---|---|---|---|---|---|
| 1 | **C01** `chore(claude): add compact Taste Skill 2.6.0` | 165 | Skill externa de diseño, en su paquete compacto. | Ninguna | Bajo |
| 2 | **C02** `chore(claude): normalize agents, skills and project instructions` | 9 | Reglas del proyecto, agentes, instrucciones e ignorados. | C01 | Bajo |
| 3 | **C03** `fix(security): restrict clinical files and disable remote signing without a channel` | 20 | F1: los documentos clínicos no se descargan por id y la firma remota queda bloqueada. | HEAD | **Alto** |
| 4 | **C04** `fix(identity): protect role changes and the single dentist account` | 12 | F2: separación de ADMIN y DENTIST y bloqueo de la cuenta del odontólogo. | C03 (usa sus clases de apoyo de pruebas) | **Alto** |
| 5 | **C05** `feat(ui): add shared visual base and common components` | 26 | R0 y R1: estilos, iconos, estados, avisos, filtros, pestañas y ajustes menores. | HEAD | Medio |
| 6 | **C06** `feat(navigation): recreate screens per identity and track unsaved changes` | 8 | Cambiar de paciente crea una pantalla nueva y se puede avisar de cambios sin guardar. | C05 | **Alto** |
| 7 | **C07** `feat(security): lock the session globally on inactivity` | 25 | Bloqueo a los 5 minutos, cierre entre pestañas, limpieza y menú general. | C05, C06 | **Alto** |
| 8 | **C08** `feat(agenda): redesign agenda views and filters` | 22 | R3: vistas, filtros, bloques de cita y regreso al origen. | C05, C07 | Medio |
| 9 | **C09** `feat(dashboard): redesign the daily panel` | 7 | R2: indicadores, próxima cita, respuestas y actualización segura. | C05, C07, C08 | Medio |
| 10 | **C10** `feat(patients): redesign patient list, form and record` | 28 | R4.1 a R4.3: lista, formularios y ficha. | C05 a C08 | **Alto** |
| 11 | **C11** `feat(finance): isolate records by identity and adopt shared patterns` | 25 | Cuentas, órdenes, gastos, laboratorios y reportes con las piezas comunes. | C05, C06 | Medio |
| 12 | **C12** `feat(documents): redesign documents with an embedded PDF viewer` | 38 | R5.1 y R5.2, más la parte visual de F1. | C03, C05 a C07 | **Alto** |
| 13 | **C13** `feat(clinical): protect clinical record navigation and writes` | 44 | R5.3, R5.4-A y R5.4-A2: estructura, identidad, integridad y avisos. | C05 a C07, C10 a C12 | **Alto** |
| 14 | **C14** `docs(audit): add closing audit and clinical validation material` | 7 + este documento | Auditorías, propuesta de R5.4-B, cuestionario y esta propuesta. | C13 | Bajo |
| 15 | **C15** `docs(evidence): add screenshots for the visual base through patients` | 976 | Capturas de C2 y R0 a R4.3, y de sesión. | C14 | Medio |
| 16 | **C16** `docs(evidence): add screenshots for documents and clinical records` | 1092 | Capturas de R5 a R5.4-B. | C14 | Medio |


### C01. `chore(claude): add compact Taste Skill 2.6.0`

Skill externa de diseño, en su paquete compacto.

- **Archivos:** 165 (0 modificados, 165 nuevos; 1.49 MB)
- **Motivo:** Es material de terceros con licencia propia. Separada, se puede actualizar o quitar sin tocar el producto.
- **Dependencias:** Ninguna
- **Pruebas:** Comprobar que la licencia y los `OFL.txt` están incluidos y que `skills-lock.json` coincide con el paquete.
- **Riesgo de mezclar:** Si se mezcla con código, sus 165 archivos ocultan cambios del producto.
- **Observaciones:** No forma parte de la aplicación.

Rutas: lista completa en el anexo B.

### C02. `chore(claude): normalize agents, skills and project instructions`

Reglas del proyecto, agentes, instrucciones e ignorados.

- **Archivos:** 9 (7 modificados, 2 nuevos; 0.03 MB)
- **Motivo:** `CLAUDE.md` y `.gitignore` ya mencionan la skill de C01; por eso va después y no se separan sus líneas.
- **Dependencias:** C01
- **Pruebas:** Lectura; confirmar con `git check-ignore` que `.env.local`, `backups/` y `backend/var/` siguen ignorados.
- **Riesgo de mezclar:** `.gitignore` debe entrar antes que el resto: protege las etapas siguientes.
- **Observaciones:** Incluye el `.gitignore` tal como está hoy; no se propone cambiarlo.

Rutas; (N) indica archivo nuevo:

- `.claude/agents/` (3): jd-judge-a.md (N), jd-judge-b.md (N), sonnet-developer.md
- `.claude/skills/angular-frontend/` (1): SKILL.md
- `.claude/skills/java-backend/` (1): SKILL.md
- `.claude/skills/odontologia-ui-ux/` (1): SKILL.md
- `(raíz)/` (3): .gitignore, CLAUDE.md, README-INSTALACION.md

### C03. `fix(security): restrict clinical files and disable remote signing without a channel`

F1: los documentos clínicos no se descargan por id y la firma remota queda bloqueada.

- **Archivos:** 20 (8 modificados, 12 nuevos; 0.14 MB)
- **Motivo:** Es una sola corrección con sus pruebas y las clases de apoyo que usan.
- **Dependencias:** HEAD
- **Pruebas:** Ensayo sin base: 248 pruebas, 0 fallos, 15 omitidas. Falta `FileStorageIntegrationTest` con PostgreSQL.
- **Riesgo de mezclar:** Mezclarlo con F2 impediría revertir uno sin el otro.
- **Observaciones:** Entre C03 y C12 la pantalla de documentos todavía ofrece crear enlaces y el servidor los rechaza con 409. Es seguro, pero esa versión intermedia no debe desplegarse.

Rutas; (N) indica archivo nuevo:

- `backend/src/main/java/com/sonrisa/documents/issuance/` (4): PatientDocumentController.java, PublicSigningController.java, SigningService.java, SimulatedDelivery.java (N)
- `backend/src/main/java/com/sonrisa/storage/application/` (1): FileService.java
- `backend/src/main/java/com/sonrisa/storage/domain/` (1): FileCategory.java
- `backend/src/main/resources/` (1): application.properties
- `backend/src/test/java/com/sonrisa/documents/issuance/` (6): DocumentAccessWebTest.java (N), RemoteSigningDisabledWebTest.java (N), RemoteSigningSecurityWebTest.java (N), SigningFixtures.java (N), SigningWebSupport.java (N), SimulatedDeliveryTest.java (N)
- `backend/src/test/java/com/sonrisa/storage/` (1): FileStorageIntegrationTest.java
- `backend/src/test/java/com/sonrisa/storage/web/` (1): FileAccessWebTest.java (N)
- `backend/src/test/java/com/sonrisa/support/` (4): NoOpTransactionManager.java (N), RolePermissionGrants.java (N), RoleSessions.java (N), WebSecurityImports.java (N)
- `backend/src/test/resources/` (1): application-test.properties

### C04. `fix(identity): protect role changes and the single dentist account`

F2: separación de ADMIN y DENTIST y bloqueo de la cuenta del odontólogo.

- **Archivos:** 12 (7 modificados, 5 nuevos; 0.11 MB)
- **Motivo:** Backend, pantalla de usuarios y pruebas expresan la misma regla.
- **Dependencias:** C03 (usa sus clases de apoyo de pruebas)
- **Pruebas:** Ensayo sin base: 289 pruebas, 0 fallos, 15 omitidas. Frontend: 592 de 592. Faltan las pruebas de identidad con PostgreSQL.
- **Riesgo de mezclar:** Un error aquí puede dejar sin acceso al odontólogo o ampliar permisos.
- **Observaciones:** `backend/README.md` también contiene líneas de F1. Podrían separarse por bloques, pero son documentación y no aporta: se mantiene entero aquí.

Rutas; (N) indica archivo nuevo:

- `backend/` (1): README.md
- `backend/src/main/java/com/sonrisa/identity/application/` (1): UserAdminService.java
- `backend/src/main/java/com/sonrisa/identity/persistence/` (1): UserRepository.java
- `backend/src/test/java/com/sonrisa/clinical/core/web/` (1): ClinicalRecordAccessWebTest.java (N)
- `backend/src/test/java/com/sonrisa/identity/` (2): LastAdminIntegrationTest.java, UserAdminIntegrationTest.java
- `backend/src/test/java/com/sonrisa/identity/security/` (1): RolePermissionMatrixTest.java (N)
- `backend/src/test/java/com/sonrisa/identity/web/` (2): DentistAccountWebTest.java (N), RoleAdministrationWebTest.java (N)
- `frontend/src/app/features/admin/` (2): users.page.spec.ts, users.page.ts
- `ops/db/` (1): check-dentist-accounts.sql (N)

### C05. `feat(ui): add shared visual base and common components`

R0 y R1: estilos, iconos, estados, avisos, filtros, pestañas y ajustes menores.

- **Archivos:** 26 (19 modificados, 7 nuevos; 0.19 MB)
- **Motivo:** Todo lo posterior usa estas piezas.
- **Dependencias:** HEAD
- **Pruebas:** Ensayo: 592 de 592.
- **Riesgo de mezclar:** `styles.scss` acumula cambios de R0 a R5.4. Separarlo por fase exigiría reconstruir versiones que nunca se guardaron.
- **Observaciones:** Por eso contiene algunos estilos que se usan desde commits posteriores. La navegación agrupada de R1 está en C07.

Rutas; (N) indica archivo nuevo:

- `docs/ux/` (3): C2-DIAGNOSTICO_VISUAL_SONRISA.md (N), R0_BASE_VISUAL_IMPLEMENTACION.md (N), R1_ESTRUCTURA_COMUN_IMPLEMENTACION.md (N)
- `frontend/src/app/features/admin/` (1): roles.page.ts
- `frontend/src/app/features/messaging/` (4): effective-config-panel.component.ts, history-panel.component.ts, messaging.models.ts, whatsapp.page.ts
- `frontend/src/app/features/professionals/` (1): professionals.page.html
- `frontend/src/app/features/services/` (3): service-tariffs.component.ts, services.page.html, services.page.ts
- `frontend/src/app/features/shell/errors/` (2): no-access.page.ts, not-found.page.ts
- `frontend/src/app/shared/ui/` (9): appointment-row.component.ts (N), filter-bar.component.ts (N), icon.component.ts, notice.component.ts (N), sheet.component.ts, state-message.component.ts, status-badge.component.ts, sticky-actions.component.ts, tabs.component.ts (N)
- `frontend/src/app/shared/util/` (2): format.ts, http-errors.ts
- `frontend/src/` (1): styles.scss

### C06. `feat(navigation): recreate screens per identity and track unsaved changes`

Cambiar de paciente crea una pantalla nueva y se puede avisar de cambios sin guardar.

- **Archivos:** 8 (2 modificados, 6 nuevos; 0.02 MB)
- **Motivo:** Es infraestructura común de pacientes, documentos, finanzas e historia.
- **Dependencias:** C05
- **Pruebas:** Ensayo: 595 de 595.
- **Riesgo de mezclar:** Protege contra mezclar datos de dos pacientes. Si se omite, C08 a C13 no compilan o pierden esa protección.
- **Observaciones:** `app.routes.ts` y `app.config.ts` se mantienen completos.

Rutas; (N) indica archivo nuevo:

- `frontend/src/app/` (2): app.config.ts, app.routes.ts
- `frontend/src/app/core/navigation/` (5): identity-reuse.strategy.ts (N), testing.ts (N), unsaved-changes.service.spec.ts (N), unsaved-changes.service.ts (N), while-open.ts (N)
- `frontend/src/app/shared/ui/` (1): unsaved-changes.component.ts (N)

### C07. `feat(security): lock the session globally on inactivity`

Bloqueo a los 5 minutos, cierre entre pestañas, limpieza y menú general.

- **Archivos:** 25 (15 modificados, 10 nuevos; 0.09 MB)
- **Motivo:** El menú cierra la sesión mediante el bloqueo; sus pruebas fallan si se separan.
- **Dependencias:** C05, C06
- **Pruebas:** Ensayo: 639 de 639. Falta el vencimiento con servidor real.
- **Riesgo de mezclar:** En el primer ensayo el menú iba al final y fallaban entre 2 y 4 pruebas en cada paso intermedio.
- **Observaciones:** `shell.component.*` mezcla R1, sesión, R4.2 y R5.4-A2. Incluye tres piezas clínicas de avisos y el origen de la cita porque el menú las importa.

Rutas; (N) indica archivo nuevo:

- `docs/seguridad/` (1): PROTECCION_GLOBAL_SESION_E_INACTIVIDAD.md (N)
- `frontend/` (3): angular.json, tsconfig.app.json, tsconfig.spec.json
- `frontend/src/app/` (1): app.ts
- `frontend/src/app/core/auth/` (8): auth.guards.ts, auth.interceptor.ts, browser-store.ts (N), session-lock.service.spec.ts (N), session-lock.service.ts (N), session.service.ts, user-activity.service.spec.ts (N), user-activity.service.ts (N)
- `frontend/src/app/features/agenda/` (1): appointment-origin.service.ts (N)
- `frontend/src/app/features/auth/login/` (3): login.page.html, login.page.scss, login.page.ts
- `frontend/src/app/features/clinical/core/` (3): clinical-errors.ts, clinical-notices.component.ts (N), clinical-writes.service.ts (N)
- `frontend/src/app/features/shell/layout/` (4): shell.component.html, shell.component.scss, shell.component.spec.ts, shell.component.ts
- `frontend/src/` (1): test-setup.ts (N)

### C08. `feat(agenda): redesign agenda views and filters`

R3: vistas, filtros, bloques de cita y regreso al origen.

- **Archivos:** 22 (15 modificados, 7 nuevos; 0.17 MB)
- **Motivo:** Pantalla y estilos de Agenda cambian juntos.
- **Dependencias:** C05, C07
- **Pruebas:** Ensayo: 655 de 655.
- **Riesgo de mezclar:** Pacientes y Panel reutilizan la fila de cita definida aquí.
- **Observaciones:** Incluye `appointment-card.component.ts`, aparentemente sin uso; no se elimina.

Rutas; (N) indica archivo nuevo:

- `docs/ux/` (1): R3_AGENDA_IMPLEMENTACION.md (N)
- `frontend/src/app/features/agenda/` (20): agenda-filters.spec.ts (N), agenda-filters.ts (N), agenda.models.ts, agenda.page.html, agenda.page.scss, agenda.page.spec.ts, agenda.page.ts, appointment-block.component.scss (N), appointment-block.component.ts (N), appointment-card.component.ts, appointment-detail.page.html, appointment-detail.page.scss, appointment-detail.page.ts, appointment-form.page.html, appointment-form.page.ts, appointment-row.ts (N), calendar-grid.component.scss, calendar-grid.component.ts, calendar-month.component.scss, calendar-month.component.ts
- `frontend/src/app/shared/ui/` (1): shared-patterns.spec.ts (N)

### C09. `feat(dashboard): redesign the daily panel`

R2: indicadores, próxima cita, respuestas y actualización segura.

- **Archivos:** 7 (4 modificados, 3 nuevos; 0.08 MB)
- **Motivo:** Panel con su prueba de navegación hacia Agenda.
- **Dependencias:** C05, C07, C08
- **Pruebas:** Ensayo: 692 de 692.
- **Riesgo de mezclar:** Se implementó antes que Agenda, pero su versión final usa piezas de C08.
- **Observaciones:** El orden sigue dependencias, no fechas.

Rutas; (N) indica archivo nuevo:

- `docs/ux/` (1): R2_PANEL_IMPLEMENTACION.md (N)
- `frontend/src/app/features/agenda/` (1): agenda-navigation.spec.ts (N)
- `frontend/src/app/features/dashboard/` (5): dashboard-view.ts (N), dashboard.page.html, dashboard.page.scss, dashboard.page.spec.ts, dashboard.page.ts

### C10. `feat(patients): redesign patient list, form and record`

R4.1 a R4.3: lista, formularios y ficha.

- **Archivos:** 28 (16 modificados, 12 nuevos; 0.25 MB)
- **Motivo:** Las tres pantallas comparten estilos, contexto de búsqueda y pruebas.
- **Dependencias:** C05 a C08
- **Pruebas:** Ensayo: 787 de 787.
- **Riesgo de mezclar:** Contiene reglas de privacidad e identidad del paciente.
- **Observaciones:** Supera las 400 líneas orientativas. Separar lista, formulario y ficha obligaría a partir archivos y pruebas comunes.

Rutas; (N) indica archivo nuevo:

- `docs/ux/` (4): R4_1_LISTA_PACIENTES_IMPLEMENTACION.md (N), R4_2_FORMULARIOS_PACIENTES_IMPLEMENTACION.md (N), R4_3_FICHA_PACIENTE_IMPLEMENTACION.md (N), R4_DIAGNOSTICO_PACIENTES.md (N)
- `frontend/src/app/features/patients/` (24): consent-section.component.ts, patient-appointments.slot.spec.ts, patient-appointments.slot.ts, patient-detail-flow.spec.ts (N), patient-detail.page.html, patient-detail.page.scss (N), patient-detail.page.spec.ts, patient-detail.page.ts, patient-form-leave.spec.ts (N), patient-form.page.html, patient-form.page.scss (N), patient-form.page.spec.ts, patient-form.page.ts, patient-list-context.service.spec.ts (N), patient-list-context.service.ts (N), patient-list.page.html, patient-list.page.scss (N), patient-list.page.spec.ts, patient-list.page.ts, patient-section.scss (N), patient.models.ts, patients.routes.ts, preferences-section.component.ts, representatives-section.component.ts

### C11. `feat(finance): isolate records by identity and adopt shared patterns`

Cuentas, órdenes, gastos, laboratorios y reportes con las piezas comunes.

- **Archivos:** 25 (25 modificados, 0 nuevos; 0.20 MB)
- **Motivo:** Cambios pequeños y del mismo tipo en un módulo.
- **Dependencias:** C05, C06
- **Pruebas:** Ensayo: 787 de 787.
- **Riesgo de mezclar:** Evita que un pago tardío se muestre en otra cuenta.
- **Observaciones:** No cambia cálculos ni contratos.

Rutas; (N) indica archivo nuevo:

- `frontend/src/app/features/finance/account/` (2): patient-account.page.html, patient-account.page.ts
- `frontend/src/app/features/finance/config/` (2): finance-config.page.html, finance-config.page.ts
- `frontend/src/app/features/finance/` (7): credit-form.component.ts, finance.routes.ts, order-form.component.ts, payment-form.component.ts, reason-dialog.component.ts, receipt-sheet.component.ts, refund-form.component.ts
- `frontend/src/app/features/finance/expenses/` (3): expenses.page.html, expenses.page.scss, expenses.page.ts
- `frontend/src/app/features/finance/labs/` (6): lab-payment-form.component.ts, laboratories.page.html, laboratories.page.ts, laboratory-detail.page.html, laboratory-detail.page.ts, order-labs.component.ts
- `frontend/src/app/features/finance/orders/` (2): order-detail.page.html, order-detail.page.ts
- `frontend/src/app/features/finance/reports/` (3): finance-reports.page.html, finance-reports.page.scss, finance-reports.page.ts

### C12. `feat(documents): redesign documents with an embedded PDF viewer`

R5.1 y R5.2, más la parte visual de F1.

- **Archivos:** 38 (28 modificados, 10 nuevos; 0.43 MB)
- **Motivo:** `document-detail.page` contiene a la vez los cambios de F1, R5.1 y R5.2.
- **Dependencias:** C03, C05 a C07
- **Pruebas:** Ensayo: 853 de 853.
- **Riesgo de mezclar:** Quita del cliente la creación de enlaces de firma; separarlo dejaría la pantalla sin compilar.
- **Observaciones:** La página pública `/firmar` no cambió.

Rutas; (N) indica archivo nuevo:

- `docs/seguridad/` (1): R5_1_PROTECCION_PDF_Y_CAMBIOS_SIN_GUARDAR.md (N)
- `docs/ux/` (1): R5_2_DOCUMENTOS_IMPLEMENTACION.md (N)
- `frontend/src/app/features/documents/` (3): document.models.ts, documents-api.service.ts, documents-redesign.spec.ts (N)
- `frontend/src/app/features/documents/patient/` (22): document-approval.component.html, document-approval.component.scss, document-approval.component.spec.ts, document-approval.component.ts, document-detail.page.html, document-detail.page.scss, document-detail.page.ts, document-draft-leave.spec.ts (N), document-patient.component.ts (N), document-selections.component.spec.ts, document-selections.component.ts, document-status.ts, linked-documents.component.html, linked-documents.component.spec.ts, linked-documents.component.ts, new-document.page.ts, patient-documents.page.html (N), patient-documents.page.scss (N), patient-documents.page.ts, patient-documents.routes.ts, patient-documents.spec.ts, pdf-session.spec.ts (N)
- `frontend/src/app/features/documents/rules/` (2): rules.page.html, rules.page.ts
- `frontend/src/app/features/documents/templates/` (7): catalog.page.html, catalog.page.ts, template-detail.page.html, template-detail.page.ts, version-review.page.html, version-review.page.scss, version-review.page.ts
- `frontend/src/app/shared/ui/` (2): pdf-frame.component.spec.ts (N), pdf-frame.component.ts (N)

### C13. `feat(clinical): protect clinical record navigation and writes`

R5.3, R5.4-A y R5.4-A2: estructura, identidad, integridad y avisos.

- **Archivos:** 44 (26 modificados, 18 nuevos; 0.41 MB)
- **Motivo:** Las tres fases modifican los mismos componentes. No hay versiones intermedias para separarlas.
- **Dependencias:** C05 a C07, C10 a C12
- **Pruebas:** Ensayo: 1094 de 1094.
- **Riesgo de mezclar:** Es el código clínico más delicado y el commit más extenso.
- **Observaciones:** La banda de alertas está implementada sin aprobación clínica. El commit guarda trabajo; no lo aprueba.

Rutas; (N) indica archivo nuevo:

- `docs/ux/` (5): R5_3_DIAGNOSTICO_ESTRUCTURA_HISTORIA.md (N), R5_3_HISTORIA_CLINICA_IMPLEMENTACION.md (N), R5_4_A2_PROTECCION_CAMBIOS_Y_ERRORES_IMPLEMENTACION.md (N), R5_4_A_INTEGRIDAD_IMPLEMENTACION.md (N), R5_4_DIAGNOSTICO_REGISTROS_CLINICOS.md (N)
- `frontend/src/app/core/navigation/` (1): patient-identity.spec.ts (N)
- `frontend/src/app/features/clinical/` (1): clinical.routes.ts
- `frontend/src/app/features/clinical/core/` (21): anamnesis-section.component.ts, clinical-alerts.component.ts (N), clinical-alerts.spec.ts (N), clinical-app.testing.ts (N), clinical-entries-section.component.ts, clinical-location.spec.ts (N), clinical-overview.spec.ts (N), clinical-record.page.html, clinical-record.page.scss, clinical-record.page.ts, encounter-leave.spec.ts (N), encounter-panel.component.html, encounter-panel.component.scss, encounter-panel.component.ts, encounters-section.component.ts, form-changes.ts (N), last-encounters.component.ts (N), late-results.spec.ts (N), summary-section.component.ts, timeline-section.component.ts, unsaved-forms.spec.ts (N)
- `frontend/src/app/features/clinical/diagnoses/` (3): diagnoses-section.component.html, diagnoses-section.component.scss, diagnoses-section.component.ts
- `frontend/src/app/features/clinical/odontogram/` (5): odontogram-integrity.spec.ts (N), odontogram-section.component.html, odontogram-section.component.scss, odontogram-section.component.ts, odontogram.models.ts
- `frontend/src/app/features/clinical/orthodontics/` (2): orthodontics-section.component.scss, orthodontics-section.component.ts
- `frontend/src/app/features/clinical/plans/` (6): plan-item-form.component.html, plan-item-form.component.ts, plans-integrity.spec.ts (N), plans-section.component.html, plans-section.component.scss, plans-section.component.ts

### C14. `docs(audit): add closing audit and clinical validation material`

Auditorías, propuesta de R5.4-B, cuestionario y esta propuesta.

- **Archivos:** 7 + este documento (1 modificados, 6 nuevos; 1.56 MB)
- **Motivo:** Documentos que no pertenecen a una sola pantalla.
- **Dependencias:** C13
- **Pruebas:** Lectura; comprobar que no contienen datos personales.
- **Riesgo de mezclar:** El PDF del cuestionario es binario (1,4 MB); cada versión nueva se suma completa al historial.
- **Observaciones:** Debe agregarse también este documento, creado después del inventario.

Rutas; (N) indica archivo nuevo:

- `docs/auditorias/` (1): AUDITORIA_CIERRE_PROYECTO.md (N)
- `docs/ux/` (5): INVENTARIO_GIT_INICIAL_SEGURIDAD_PANEL.md (N), R5_4_B_DIAGNOSTICO_Y_PROPUESTA_ODONTOGRAMA.md (N), R5_4_B_VALIDACION_CLINICA_ODONTOGRAMA.md (N), R5_4_B_VALIDACION_CLINICA_ODONTOGRAMA.pdf (N), R5_DIAGNOSTICO_DOCUMENTOS_HISTORIA.md (N)
- `odd/tasks/` (1): modulo-financiero.md

### C15. `docs(evidence): add screenshots for the visual base through patients`

Capturas de C2 y R0 a R4.3, y de sesión.

- **Archivos:** 976 (0 modificados, 976 nuevos; 45.05 MB)
- **Motivo:** Evidencia separada del código para poder omitirla.
- **Dependencias:** C14
- **Pruebas:** Revisión visual completa: solo datos ficticios.
- **Riesgo de mezclar:** Aumenta de forma permanente el tamaño del repositorio.
- **Observaciones:** **Opcional:** ver la decisión 2 de la sección 6.

Rutas: lista completa en el anexo C.

### C16. `docs(evidence): add screenshots for documents and clinical records`

Capturas de R5 a R5.4-B.

- **Archivos:** 1092 (0 modificados, 1092 nuevos; 52.67 MB)
- **Motivo:** Igual que C15; incluye pantallas clínicas simuladas.
- **Dependencias:** C14
- **Pruebas:** Revisión visual completa: solo datos ficticios.
- **Riesgo de mezclar:** Igual que C15.
- **Observaciones:** **Opcional.**

Rutas: lista completa en el anexo C.


## 6. Dependencias y orden recomendado

`C01 → C02 → C03 → C04 → C05 → C06 → C07 → C08 → C09 → C10 → C11 → C12 → C13 → C14 → (C15 → C16)`

### Cómo se comprobó

Se extrajo `HEAD` con `git archive` a una carpeta temporal y se superpusieron los grupos en orden. De C04 a C13, la comprobación estricta de tipos dio 0 errores en la aplicación y en las pruebas.

| Paso | Frontend | Backend sin base de datos |
|---|---|---|
| C03 | Sin cambios | 248 pruebas, 0 fallos, 15 omitidas |
| C04 | 592 de 592 | 289 pruebas, 0 fallos, 15 omitidas |
| C05 | 592 de 592 | Sin cambios |
| C06 | 595 de 595 | Sin cambios |
| C07 | 639 de 639 | Sin cambios |
| C08 | 655 de 655 | Sin cambios |
| C09 | 692 de 692 | Sin cambios |
| C10 | 787 de 787 | Sin cambios |
| C11 | 787 de 787 | Sin cambios |
| C12 | 853 de 853 | Sin cambios |
| C13 | **1094 de 1094** | Sin cambios |

El código del frontend resultante es igual al del directorio de trabajo, salvo finales de línea. El ensayo corrigió dos errores de la primera agrupación: una clase de apoyo de pruebas que F1 necesita y el lugar del menú general.

**Lo que el ensayo no cubre:** pruebas con PostgreSQL, compilación de producción en cada paso y aplicación en ejecución.

Los commits intermedios sirven para revisar y revertir. **Solo la versión completa, hasta C13, debe ejecutarse o desplegarse.**

### Decisiones para el usuario

1. **¿El repositorio remoto es privado?** Si es público, no se debe subir: el historial contiene la especificación, el análisis de la contabilidad del consultorio y el detalle de los controles de seguridad.
2. **¿Se versionan las capturas (C15 y C16)?** Suman 98 MB, frente a 3,7 MB de todo el historial actual. El `.gitignore` ya excluye las imágenes de evidencia en `docs/evidencias/`. **Recomendación:** no incluirlas y guardarlas en la copia externa. Los documentos mantendrían sus referencias, pero las imágenes no se verían en GitHub. Hasta decidirlo, seguirán apareciendo como archivos sin seguimiento.

### Casos de atención especial

| Caso | Situación |
|---|---|
| Migraciones Flyway | Ninguna con cambios. V1 a V30 en commits; de ellas, V8 a V30 en los 68 no subidos |
| Configuración | `application.properties` y `application-test.properties` (C03), `angular.json` y `tsconfig.*` (C07), `.gitignore` (C02) |
| Scripts de instalación | Sin cambios; `README-INSTALACION.md` en C02. Los de `ops/` ya están en commits |
| Workflows CI | Sin cambios. `ci.yml` está en `ac49a4c`, ya remoto. **Subir una rama `feat/**` inicia el CI** |
| Pruebas de integración | Tres modificadas: `FileStorageIntegrationTest` (C03), `UserAdminIntegrationTest` y `LastAdminIntegrationTest` (C04). No ejecutadas |
| Binarios | 2068 capturas, 10 fuentes de Taste Skill y un PDF |
| Documentos grandes | El PDF del cuestionario, 1,4 MB |
| Generados | Todos ignorados. Ninguno en la propuesta |
| Configuración local | `backend/.env.local`, `.atl/`, `.codegraph/` y configuración local de Claude Code: ignorados |
| Datos clínicos | C03, C04, C06, C07, C10, C12 y C13 contienen código que los protege o los muestra; no contienen datos |

## 7. Archivos sensibles o excluidos

**Excluidos de todos los commits:** credenciales locales, respaldos, almacenamiento privado, evidencias locales, originales del consultorio y archivos generados.

**Búsqueda de secretos.** Se revisaron por patrones los archivos de texto con cambios y las líneas agregadas en los 68 commits: claves privadas, tokens de GitHub, Meta, AWS, Google y otros servicios, JWT, contraseñas asignadas y direcciones con credenciales. **No hubo coincidencias.** Una búsqueda por patrones reduce el riesgo, pero no garantiza la ausencia.

**Datos que quedarían visibles al subir:**

- Cinco documentos de `docs/auditorias/` ya incluidos en commits contienen la ruta local del equipo, con el nombre de usuario de Windows.
- Los 68 commits llevan el correo personal del autor. Si GitHub tiene activada la protección de correo, puede rechazar la subida. No se propone reescribir el historial.
- Un archivo de licencia de Taste Skill contiene el correo público de los autores de una fuente.

**Capturas.** Los informes indican que se tomaron con respuestas simuladas. En esta tarea se miraron seis y todas muestran datos ficticios. Antes de aprobar C15 y C16 se deben revisar todas, junto con las figuras del PDF de C14.

## 8. Riesgos

| Riesgo | Efecto | Medida |
|---|---|---|
| Fallo del equipo hoy | Se pierden los 2504 archivos y 68 commits | Copia externa inmediata, antes de los commits |
| `git add .` | Incluye capturas u otros archivos no revisados | Agregar solo rutas de la lista y comparar antes de cada commit |
| Subir a un repositorio público | Exposición de información del consultorio | Confirmar privacidad primero |
| Cambios durante el proceso | La lista deja de coincidir | No desarrollar hasta terminar y repetir el inventario al empezar |
| Finales de línea (`core.autocrlf=true`) | Las huellas del disco y de Git no coinciden aunque el contenido sea el mismo | Comparar con Git o ignorando finales de línea |
| Desplegar un commit intermedio | Pantallas y servidor desfasados | Usar solo la versión completa |
| Confundir guardado con aprobado | Código clínico sin validar tratado como definitivo | Mantener la matriz de cierre |
| CI en rojo tras subir | F1 y F2 nunca se probaron con PostgreSQL | Tratarlo como hallazgo; la copia sigue siendo válida |

**Archivos de mayor riesgo:** `SigningService`, `FileService` y `FileCategory` (C03); `UserAdminService` (C04); `identity-reuse.strategy.ts` (C06); `session-lock.service.ts` y `auth.interceptor.ts` (C07); `document-detail.page.ts` (C12); `odontogram-section`, `plans-section`, `encounter-panel` y `clinical-record.page` (C13).

## 9. Estrategia de respaldo

### Situación actual

| Contenido | Protección |
|---|---|
| 19 commits de la fase 0 | En el remoto, según la última referencia conocida |
| 68 commits | Solo en este equipo |
| 2504 archivos con cambios | Solo en este equipo y sin historial |
| Archivos ignorados y base de datos | Solo en este equipo; Git nunca los protegerá |

### Pasos, cada uno con autorización propia

1. **Copia externa inmediata.** Copiar el proyecto completo, incluida `.git`, a un disco externo cifrado. Se pueden omitir `node_modules`, `target`, `dist` y `.angular`. Contiene credenciales y datos privados: no debe ir a una nube sin cifrar.
2. **Verificar la copia.** Generar huellas SHA-256 en origen y destino y compararlas; ejecutar `git fsck --full` en la copia.
3. **Repetir el inventario** y detener el proceso si difiere de este documento.
4. **Crear los commits** en orden, solo con las rutas listadas. Antes de cada uno, comparar `git diff --cached --name-only` con su lista. Después, ejecutar sus pruebas.
5. **Confirmar que el repositorio es privado** y quién tiene acceso.
6. **Subir la rama** sin forzar. No modificar `main`.
7. **Verificar el remoto.** Clonarlo en una carpeta nueva y comprobar:
   - `git rev-parse HEAD` y `git rev-parse HEAD^{tree}` son iguales en ambos lados;
   - `git fsck --full` no informa errores;
   - `git rev-list --count HEAD --not --remotes` devuelve 0 en el original, después de actualizar las referencias;
   - la compilación y las pruebas funcionan desde el clon.
8. **Revisar el CI**, que incluye PostgreSQL en una instancia propia.
9. **Proteger lo que Git no cubre:** base de datos, almacenamiento privado, configuración local, originales y capturas.

**Qué respaldar antes de seguir desarrollando:** como mínimo, los pasos 1 y 2. Son los que eliminan hoy la dependencia de un solo equipo.

El código se considerará protegido solo cuando el paso 7 termine correctamente. El proyecto completo, cuando también lo haga el paso 9.

## 10. Estado final de Git

Comprobación repetida al terminar y comparada con el inventario inicial.

| Dato | Inicial | Final |
|---|---|---|
| Rama | `feat/documents-professional-link` | Igual |
| HEAD | `bfea90225624f0940c75908c0107a2607f738eed` | Igual |
| Referencias, stash y configuración de Git | — | Sin cambios |
| `git diff --stat` | 173 archivos, +6843 / −2633 | Igual |
| Modificados / eliminados / preparados | 173 / 0 / 0 | Igual |
| Sin seguimiento | 2331 | 2332 |
| Total de archivos con cambios | 2504 | 2505 |
| Entradas de `git status --short` | 247 | 248 |

El único archivo nuevo es `docs/auditorias/PROPUESTA_BLOQUE_1_PROTECCION_GIT.md`. Los otros 2504 conservan la misma huella SHA-256.

No se ejecutó ninguna de las operaciones de Git prohibidas. Las pruebas se hicieron en una copia temporal, fuera del repositorio.


## Anexo A. Archivos de cada commit de la rama

Agrupados por carpeta. Incluye los 19 commits ya presentes en el remoto.

**1. `00cca12` chore: remove github pages deployment workflow** (1)

- `.github/workflows/` (1): deploy-pages.yml

**2. `ac2a256` docs: add Sonrisa functional specifications** (2)

- `.github/docs/` (2): Sonrisa_Requerimientos_Funcionales_y_Flujos_v1.0.md, Sonrisa_Requerimientos_Funcionales_y_Flujos_v1.1.md

**3. `8e26247` chore: configure Sonrisa agents and skills** (6)

- `.claude/agents/` (2): haiku-support.md, sonnet-developer.md
- `.claude/skills/angular-frontend/` (1): SKILL.md
- `.claude/skills/odontologia-ui-ux/` (1): SKILL.md
- `(raíz)/` (2): .gitignore, CLAUDE.md

**4. `b4e0c06` docs: add agent installation instructions** (1)

- `(raíz)/` (1): README-INSTALACION.md

**5. `a4b6638` chore: protect private inputs and local artifacts in gitignore** (1)

- `(raíz)/` (1): .gitignore

**6. `101f7d9` docs: add phase 0 tracking and java-backend skill** (5)

- `.claude/skills/java-backend/` (1): SKILL.md
- `odd/tasks/` (4): fase-0-base-tecnica.md, fase-0-cierre-y-plan-de-commits.md, fase-0-roles-postgresql.md, fase-1-propuesta.md

**7. `103e955` build(backend): add Spring Boot skeleton and shared web layer** (16)

- `backend/` (5): .gitattributes, .gitignore, mvnw, mvnw.cmd, pom.xml
- `backend/.mvn/wrapper/` (1): maven-wrapper.properties
- `backend/src/main/java/com/sonrisa/` (1): SonrisaBackendApplication.java
- `backend/src/main/java/com/sonrisa/shared/config/` (2): SharedConfig.java, SonrisaProperties.java
- `backend/src/main/java/com/sonrisa/shared/web/` (3): ApiException.java, ApiExceptionHandler.java, Problems.java
- `backend/src/main/resources/` (3): application-dev.properties, application-separated-roles.properties, application.properties
- `backend/src/test/resources/` (1): application-test.properties

**8. `8ae380e` feat(audit): add append-only audit trail** (7)

- `backend/src/main/java/com/sonrisa/audit/application/` (1): AuditService.java
- `backend/src/main/java/com/sonrisa/audit/domain/` (3): AuditEvent.java, AuditEventType.java, AuditOutcome.java
- `backend/src/main/java/com/sonrisa/audit/persistence/` (1): AuditRepository.java
- `backend/src/main/java/com/sonrisa/audit/web/` (1): AuditEventController.java
- `backend/src/main/resources/db/migration/` (1): V3__audit.sql

**9. `cb8ff39` feat(identity): add session authentication, roles and user administration** (33)

- `backend/src/main/java/com/sonrisa/identity/application/` (13): AuthService.java, BootstrapAdminRunner.java, BootstrapAdminService.java, IdentityAssembler.java, IdentityConfig.java, InvalidCredentialsException.java, LoginRateLimiter.java, PasswordPolicy.java, SonrisaUserDetailsService.java, TemporaryPasswordGenerator.java, UserAdminService.java, UserSessionService.java, UserSummary.java
- `backend/src/main/java/com/sonrisa/identity/domain/` (3): RoleDefinition.java, SonrisaUserDetails.java, UserAccount.java
- `backend/src/main/java/com/sonrisa/identity/persistence/` (1): UserRepository.java
- `backend/src/main/java/com/sonrisa/identity/security/` (4): CsrfTokenCookieFilter.java, MustChangePasswordFilter.java, ProblemResponses.java, SecurityConfig.java
- `backend/src/main/java/com/sonrisa/identity/web/` (3): AdminUserController.java, AuthController.java, AuthenticatedUser.java
- `backend/src/main/resources/db/migration/` (3): V1__identity.sql, V2__spring_session.sql, V4__seed_roles_permissions.sql
- `backend/src/test/java/com/sonrisa/identity/` (1): PasswordPolicyTest.java
- `backend/src/test/java/com/sonrisa/identity/application/` (1): LoginRateLimiterTest.java
- `backend/src/test/java/com/sonrisa/identity/security/` (1): SecurityConfigWebTest.java
- `backend/src/test/java/com/sonrisa/support/` (3): AbstractIntegrationTest.java, ApiClient.java, TestSchemaInitializer.java

**10. `c042d56` feat(clinic): add clinic configuration and professionals** (9)

- `backend/src/main/java/com/sonrisa/clinic/application/` (1): ClinicService.java
- `backend/src/main/java/com/sonrisa/clinic/domain/` (2): Clinic.java, Professional.java
- `backend/src/main/java/com/sonrisa/clinic/persistence/` (1): ClinicRepository.java
- `backend/src/main/java/com/sonrisa/clinic/web/` (3): BrandingController.java, ClinicController.java, PlainText.java
- `backend/src/main/resources/db/migration/` (1): V5__clinic.sql
- `backend/src/test/java/com/sonrisa/clinic/` (1): ClinicIntegrationTest.java

**11. `4e6fbf9` feat(storage): add private file storage with integrity checks** (22)

- `backend/src/main/java/com/sonrisa/storage/application/` (6): FileRejectedException.java, FileService.java, MeasuredInputStream.java, StorageReconcileJob.java, StorageReconciler.java, VerifiedDownload.java
- `backend/src/main/java/com/sonrisa/storage/domain/` (5): AllowedType.java, FileCategory.java, FileNames.java, StoragePort.java, StoredFile.java
- `backend/src/main/java/com/sonrisa/storage/persistence/` (3): FilesystemStorage.java, StorageConfig.java, StoredFileRepository.java
- `backend/src/main/java/com/sonrisa/storage/web/` (1): FileController.java
- `backend/src/main/resources/db/migration/` (1): V6__storage.sql
- `backend/src/test/java/com/sonrisa/storage/` (2): FileStorageIntegrationTest.java, StorageRootInitializer.java
- `backend/src/test/java/com/sonrisa/storage/application/` (2): StorageReconcilerIntegrationTest.java, VerifiedDownloadTest.java
- `backend/src/test/java/com/sonrisa/storage/domain/` (1): FileValidationTest.java
- `backend/src/test/java/com/sonrisa/storage/persistence/` (1): FilesystemStorageTest.java

**12. `c42a087` feat(db): grant minimal runtime privileges** (1)

- `backend/src/main/resources/db/migration/` (1): V7__grants.sql

**13. `2d1d8e4` test(backend): add integration tests for auth, authorization and audit** (9)

- `backend/src/test/java/com/sonrisa/audit/` (2): AuditImmutabilityIntegrationTest.java, AuditIntegrationTest.java
- `backend/src/test/java/com/sonrisa/identity/` (7): AuthIntegrationTest.java, AuthorizationIntegrationTest.java, BootstrapAdminIntegrationTest.java, LastAdminIntegrationTest.java, LoginRateLimitIntegrationTest.java, SessionHardeningIntegrationTest.java, UserAdminIntegrationTest.java

**14. `7a1bdde` build(frontend): add Angular workspace configuration** (10)

- `frontend/` (10): .editorconfig, .gitignore, .prettierrc, angular.json, package-lock.json, package.json, proxy.conf.json, tsconfig.app.json, tsconfig.json, tsconfig.spec.json

**15. `e2a14bb` feat(frontend): add session handling, guards and login flow** (31)

- `frontend/` (1): README.md
- `frontend/public/` (1): favicon.ico
- `frontend/src/app/` (3): app.config.ts, app.routes.ts, app.ts
- `frontend/src/app/core/auth/` (8): auth.guards.spec.ts, auth.guards.ts, auth.interceptor.spec.ts, auth.interceptor.ts, auth.models.ts, session.service.spec.ts, session.service.ts, testing.ts
- `frontend/src/app/core/branding/` (1): branding.service.ts
- `frontend/src/app/features/auth/change-password/` (3): change-password.page.html, change-password.page.scss, change-password.page.ts
- `frontend/src/app/features/auth/login/` (4): login.page.html, login.page.scss, login.page.spec.ts, login.page.ts
- `frontend/src/app/features/shell/errors/` (2): no-access.page.ts, not-found.page.ts
- `frontend/src/app/features/shell/home/` (1): home.page.ts
- `frontend/src/app/features/shell/layout/` (3): shell.component.html, shell.component.scss, shell.component.ts
- `frontend/src/app/shared/util/` (1): http-errors.ts
- `frontend/src/` (3): index.html, main.ts, styles.scss

**16. `612243b` feat(ops): add backup and restore verification scripts** (4)

- `ops/backup/` (4): README.md, backup.ps1, common.ps1, restore-check.ps1

**17. `3a123cb` docs(ops): add prepared PostgreSQL role separation scripts** (5)

- `ops/db/roles/` (5): 01-superuser-setup.sql, 02-verify-app-cannot-alter-audit.sql, 03-cleanup-stale-test-schemas.sql, 99-rollback.sql, V7__grants.sql.proposed

**18. `ac49a4c` ci: add GitHub Actions build and test workflow** (1)

- `.github/workflows/` (1): ci.yml

**19. `deff4f5` docs: add root and backend technical documentation** (2)

- `(raíz)/` (1): README.md
- `backend/` (1): README.md

**20. `34fe88b` feat(fase-1): pacientes, servicios y agenda** (156)

- `.claude/skills/disenador-ui-ux/` (1): SKILL.md
- `.claude/skills/disenador-ui-ux/scripts/` (1): capture.mjs
- `.claude/skills/odontologia-ui-ux/` (1): SKILL.md
- `(raíz)/` (1): CLAUDE.md
- `backend/src/main/java/com/sonrisa/agenda/application/` (7): AgendaAudit.java, AppointmentCommand.java, AppointmentService.java, AppointmentView.java, DashboardService.java, ReminderService.java, ReminderSimulationJob.java
- `backend/src/main/java/com/sonrisa/agenda/domain/` (5): Appointment.java, AppointmentEvent.java, AppointmentStateMachine.java, AppointmentStatus.java, Reminder.java
- `backend/src/main/java/com/sonrisa/agenda/persistence/` (1): AppointmentRepository.java
- `backend/src/main/java/com/sonrisa/agenda/web/` (2): AppointmentController.java, DashboardController.java
- `backend/src/main/java/com/sonrisa/audit/domain/` (1): AuditEventType.java
- `backend/src/main/java/com/sonrisa/catalog/application/` (2): CatalogService.java, ServiceSummary.java
- `backend/src/main/java/com/sonrisa/catalog/domain/` (1): ServiceEntry.java
- `backend/src/main/java/com/sonrisa/catalog/persistence/` (1): ServiceRepository.java
- `backend/src/main/java/com/sonrisa/catalog/web/` (1): ServiceController.java
- `backend/src/main/java/com/sonrisa/clinic/application/` (1): ClinicService.java
- `backend/src/main/java/com/sonrisa/clinic/domain/` (1): Clinic.java
- `backend/src/main/java/com/sonrisa/clinic/persistence/` (1): ClinicRepository.java
- `backend/src/main/java/com/sonrisa/clinic/web/` (2): ClinicController.java, PlainText.java
- `backend/src/main/java/com/sonrisa/identity/security/` (1): SecurityConfig.java
- `backend/src/main/java/com/sonrisa/patient/application/` (5): CommunicationCheck.java, PatientBrief.java, PatientService.java, PrivacyService.java, RepresentativeService.java
- `backend/src/main/java/com/sonrisa/patient/domain/` (6): CommunicationPreference.java, Patient.java, PatientData.java, PrivacyConsent.java, Representative.java, TextNormalizer.java
- `backend/src/main/java/com/sonrisa/patient/persistence/` (3): PatientRepository.java, PrivacyRepository.java, RepresentativeRepository.java
- `backend/src/main/java/com/sonrisa/patient/web/` (4): Fields.java, PatientController.java, PrivacyController.java, RepresentativeController.java
- `backend/src/main/java/com/sonrisa/shared/web/` (2): PageResponse.java, PlainText.java
- `backend/src/main/resources/db/migration/` (4): V10__patients.sql, V11__appointments.sql, V8__phase1_foundation.sql, V9__catalog_services.sql
- `backend/src/test/java/com/sonrisa/agenda/` (9): AgendaTestSupport.java, AppointmentApiTest.java, AppointmentAuthorizationTest.java, AppointmentConcurrencyTest.java, AppointmentHistoryIntegrationTest.java, AppointmentStateMachineTest.java, DashboardIntegrationTest.java, ReminderSimulationIntegrationTest.java, RescheduleIntegrationTest.java
- `backend/src/test/java/com/sonrisa/audit/` (1): AuditIntegrationTest.java
- `backend/src/test/java/com/sonrisa/catalog/` (1): CatalogIntegrationTest.java
- `backend/src/test/java/com/sonrisa/identity/` (1): AuthIntegrationTest.java
- `backend/src/test/java/com/sonrisa/patient/` (5): PatientIntegrationTest.java, PatientTestSupport.java, PrivacyIntegrationTest.java, RepresentativeIntegrationTest.java, TextNormalizerTest.java
- `frontend/public/brand/` (1): logo-salud-estetica-dental.png
- `frontend/src/app/` (1): app.routes.ts
- `frontend/src/app/core/auth/` (1): testing.ts
- `frontend/src/app/core/branding/` (1): branding.service.ts
- `frontend/src/app/features/agenda/` (28): agenda-actions.spec.ts, agenda-actions.ts, agenda-api.service.spec.ts, agenda-api.service.ts, agenda-dates.spec.ts, agenda-dates.ts, agenda.models.ts, agenda.page.html, agenda.page.scss, agenda.page.spec.ts, agenda.page.ts, agenda.routes.ts, appointment-card.component.ts, appointment-detail.page.html, appointment-detail.page.scss, appointment-detail.page.spec.ts, appointment-detail.page.ts, appointment-form.page.html, appointment-form.page.spec.ts, appointment-form.page.ts, calendar-grid.component.scss, calendar-grid.component.ts, calendar-layout.spec.ts, calendar-layout.ts, calendar-month.component.scss, calendar-month.component.ts, clinic-timezone.service.ts, testing.ts
- `frontend/src/app/features/auth/change-password/` (1): change-password.page.scss
- `frontend/src/app/features/auth/login/` (4): login.page.html, login.page.scss, login.page.spec.ts, login.page.ts
- `frontend/src/app/features/dashboard/` (4): dashboard.page.html, dashboard.page.scss, dashboard.page.spec.ts, dashboard.page.ts
- `frontend/src/app/features/patients/` (19): consent-section.component.spec.ts, consent-section.component.ts, patient-appointments.slot.spec.ts, patient-appointments.slot.ts, patient-detail.page.html, patient-detail.page.spec.ts, patient-detail.page.ts, patient-form.page.html, patient-form.page.spec.ts, patient-form.page.ts, patient-list.page.html, patient-list.page.spec.ts, patient-list.page.ts, patient.models.ts, patients-api.service.spec.ts, patients-api.service.ts, patients.routes.ts, preferences-section.component.ts, representatives-section.component.ts
- `frontend/src/app/features/services/` (7): service.models.ts, services-api.service.spec.ts, services-api.service.ts, services.page.html, services.page.spec.ts, services.page.ts, services.routes.ts
- `frontend/src/app/features/shell/home/` (1): home.page.ts
- `frontend/src/app/features/shell/layout/` (4): shell.component.html, shell.component.scss, shell.component.spec.ts, shell.component.ts
- `frontend/src/app/shared/ui/` (8): brand.component.ts, icon.component.ts, pager.component.ts, sheet.component.spec.ts, sheet.component.ts, state-message.component.ts, status-badge.component.ts, sticky-actions.component.ts
- `frontend/src/app/shared/util/` (1): format.ts
- `frontend/src/` (2): index.html, styles.scss
- `odd/tasks/` (1): fase-1-pacientes-agenda.md

**21. `67b3881` feat(fase-2): historia clinica odontologica** (110)

- `.claude/skills/disenador-ui-ux/scripts/` (1): capture.mjs
- `backend/src/main/java/com/sonrisa/audit/domain/` (1): AuditEventType.java
- `backend/src/main/java/com/sonrisa/clinical/application/` (1): ClinicalGateway.java
- `backend/src/main/java/com/sonrisa/clinical/core/application/` (4): AddendumService.java, ClinicalRecordService.java, EncounterService.java, Texts.java
- `backend/src/main/java/com/sonrisa/clinical/core/domain/` (2): ClinicalCommands.java, ClinicalViews.java
- `backend/src/main/java/com/sonrisa/clinical/core/persistence/` (4): AddendumRepository.java, ClinicalRecordRepository.java, EncounterRepository.java, Rows.java
- `backend/src/main/java/com/sonrisa/clinical/core/web/` (3): AddendumController.java, ClinicalRecordController.java, EncounterController.java
- `backend/src/main/java/com/sonrisa/clinical/visual/application/` (4): DiagnosisService.java, OdontogramService.java, TimelineService.java, TreatmentPlanService.java
- `backend/src/main/java/com/sonrisa/clinical/visual/domain/` (8): Author.java, Dentition.java, DiagnosisEntry.java, Odontogram.java, TimelineItem.java, ToothCondition.java, ToothFindingEntry.java, TreatmentPlan.java
- `backend/src/main/java/com/sonrisa/clinical/visual/persistence/` (3): PlanRepository.java, TimelineRepository.java, ToothRepository.java
- `backend/src/main/java/com/sonrisa/clinical/visual/web/` (6): DiagnosisController.java, OdontogramController.java, Texts.java, TimelineController.java, ToothConditionController.java, TreatmentPlanController.java
- `backend/src/main/java/com/sonrisa/identity/security/` (1): SecurityConfig.java
- `backend/src/main/resources/db/migration/` (1): V12__clinical_record.sql
- `backend/src/test/java/com/sonrisa/audit/` (1): AuditIntegrationTest.java
- `backend/src/test/java/com/sonrisa/clinical/core/` (5): ClinicalCoreAuthorizationTest.java, ClinicalCoreTestSupport.java, ClinicalRecordTest.java, EncounterLifecycleTest.java, EncounterPlanAndAuditTest.java
- `backend/src/test/java/com/sonrisa/clinical/visual/` (6): DiagnosisApiTest.java, OdontogramApiTest.java, TimelineApiTest.java, TreatmentPlanApiTest.java, VisualAuthorizationTest.java, VisualTestSupport.java
- `backend/src/test/java/com/sonrisa/identity/` (1): AuthIntegrationTest.java
- `frontend/src/app/` (1): app.routes.ts
- `frontend/src/app/features/clinical/` (3): clinical-record.api.ts, clinical-record.models.ts, clinical.routes.ts
- `frontend/src/app/features/clinical/core/` (20): anamnesis-section.component.spec.ts, anamnesis-section.component.ts, anamnesis-view.component.ts, clinical-entries-section.component.spec.ts, clinical-entries-section.component.ts, clinical-errors.ts, clinical-fixtures.ts, clinical-record.page.html, clinical-record.page.scss, clinical-record.page.spec.ts, clinical-record.page.ts, encounter-panel.component.html, encounter-panel.component.scss, encounter-panel.component.spec.ts, encounter-panel.component.ts, encounters-section.component.spec.ts, encounters-section.component.ts, summary-section.component.ts, timeline-section.component.spec.ts, timeline-section.component.ts
- `frontend/src/app/features/clinical/diagnoses/` (7): clinical-errors.ts, diagnoses-section.component.html, diagnoses-section.component.scss, diagnoses-section.component.spec.ts, diagnoses-section.component.ts, diagnoses.api.ts, diagnoses.models.ts
- `frontend/src/app/features/clinical/odontogram/` (16): odontogram-patterns.component.scss, odontogram-patterns.component.ts, odontogram-section.component.html, odontogram-section.component.scss, odontogram-section.component.spec.ts, odontogram-section.component.ts, odontogram-tones.scss, odontogram.api.ts, odontogram.component.html, odontogram.component.scss, odontogram.component.spec.ts, odontogram.component.ts, odontogram.models.ts, testing.ts, tooth-detail.component.scss, tooth-detail.component.ts
- `frontend/src/app/features/clinical/plans/` (6): plans-section.component.html, plans-section.component.scss, plans-section.component.spec.ts, plans-section.component.ts, plans.api.ts, plans.models.ts
- `frontend/src/app/features/patients/` (3): patient-detail.page.html, patient-detail.page.spec.ts, patient-detail.page.ts
- `frontend/src/` (1): styles.scss
- `odd/tasks/` (1): fase-2-historia-clinica.md

**22. `dda3e6d` feat(fase-3): documentos y firmas** (103)

- `backend/` (1): pom.xml
- `backend/src/main/java/com/sonrisa/audit/domain/` (1): AuditEventType.java
- `backend/src/main/java/com/sonrisa/documents/core/` (1): DocumentContent.java
- `backend/src/main/java/com/sonrisa/documents/importer/` (13): DetectedField.java, DetectedSigner.java, DocxConverter.java, DocxImporter.java, DocxLimits.java, DocxPackageReader.java, FieldKeyResolver.java, ImportedImage.java, ImportedTemplate.java, InvalidDocxException.java, OoxmlNumbering.java, OoxmlStyles.java, Xml.java
- `backend/src/main/java/com/sonrisa/documents/issuance/` (7): DocumentDeliveryService.java, DocumentPdfService.java, DocumentRepository.java, DocumentService.java, PatientDocumentController.java, PublicSigningController.java, SigningService.java
- `backend/src/main/java/com/sonrisa/documents/render/` (1): PdfDocumentRenderer.java
- `backend/src/main/java/com/sonrisa/documents/rules/` (3): DocumentRuleController.java, DocumentRuleRepository.java, DocumentRuleService.java
- `backend/src/main/java/com/sonrisa/documents/templates/` (5): FieldManifest.java, StoredTemplateContent.java, TemplateController.java, TemplateRepository.java, TemplateService.java
- `backend/src/main/java/com/sonrisa/identity/security/` (1): SecurityConfig.java
- `backend/src/main/java/com/sonrisa/storage/application/` (1): FileService.java
- `backend/src/main/java/com/sonrisa/storage/domain/` (1): AllowedType.java
- `backend/src/main/resources/` (1): application.properties
- `backend/src/main/resources/db/migration/` (3): V13__document_templates.sql, V14__patient_documents.sql, V15__document_integrity.sql
- `backend/src/main/resources/documents/` (1): field-manifest.json
- `backend/src/test/java/com/sonrisa/audit/` (1): AuditIntegrationTest.java
- `backend/src/test/java/com/sonrisa/documents/` (3): DocumentIntegrityV15MigrationTest.java, DocumentSchemaIntegrationTest.java, TemplateRuleIntegrityTest.java
- `backend/src/test/java/com/sonrisa/documents/importer/` (7): DocumentFidelityTest.java, DocxBuilder.java, DocxImporterContentTest.java, DocxImporterFieldsAndSignaturesTest.java, DocxImporterHardeningTest.java, DocxImporterSecurityTest.java, FidelityFixtures.java
- `backend/src/test/java/com/sonrisa/documents/issuance/` (6): DocumentDeliveryIntegrationTest.java, DocumentIssuanceIntegrationTest.java, DocumentSigningIntegrationTest.java, DocumentTestSupport.java, RemoteSigningIntegrationTest.java, SigningLinkExpiryIntegrationTest.java
- `backend/src/test/java/com/sonrisa/documents/render/` (1): PdfDocumentRendererPrototypeTest.java
- `backend/src/test/java/com/sonrisa/documents/rules/` (1): DocumentRuleApiIntegrationTest.java
- `backend/src/test/java/com/sonrisa/documents/templates/` (1): TemplateApiIntegrationTest.java
- `backend/src/test/java/com/sonrisa/identity/` (1): AuthIntegrationTest.java
- `backend/src/test/java/com/sonrisa/storage/` (1): FileStorageIntegrationTest.java
- `backend/src/test/java/com/sonrisa/support/` (1): ApiClient.java
- `frontend/src/app/` (1): app.routes.ts
- `frontend/src/app/features/documents/` (3): catalog.routes.ts, document.models.ts, documents-api.service.ts
- `frontend/src/app/features/documents/patient/` (10): document-detail.page.html, document-detail.page.scss, document-detail.page.ts, document-status.ts, new-document.page.ts, patient-documents.page.ts, patient-documents.routes.ts, patient-documents.spec.ts, sign-sheet.component.ts, signing-statements.ts
- `frontend/src/app/features/documents/rules/` (3): rules.page.html, rules.page.spec.ts, rules.page.ts
- `frontend/src/app/features/documents/templates/` (11): catalog.page.html, catalog.page.spec.ts, catalog.page.ts, template-detail.page.html, template-detail.page.spec.ts, template-detail.page.ts, template-labels.ts, version-review.page.html, version-review.page.scss, version-review.page.spec.ts, version-review.page.ts
- `frontend/src/app/features/patients/` (2): patient-detail.page.html, patient-detail.page.ts
- `frontend/src/app/features/shell/layout/` (1): shell.component.ts
- `frontend/src/app/features/signing/` (6): signing.constants.ts, signing.page.html, signing.page.scss, signing.page.spec.ts, signing.page.ts, signing.routes.ts
- `frontend/src/app/shared/ui/` (2): icon.component.ts, signature-pad.component.ts
- `odd/tasks/` (1): fase-3-documentos-firmas.md

**23. `b19c8c7` feat(documents): preserve DOCX fidelity and signatures** (58)

- `backend/` (1): pom.xml
- `backend/src/main/java/com/sonrisa/documents/conversion/` (5): ConversionException.java, ConversionProperties.java, ConvertedPdf.java, LibreOfficeConverter.java, PdfVerifier.java
- `backend/src/main/java/com/sonrisa/documents/fidelity/` (4): BasePdfProvider.java, ConvertingBasePdfProvider.java, FieldMapProvider.java, FileFieldMapProvider.java
- `backend/src/main/java/com/sonrisa/documents/importer/` (1): DocxPackageValidator.java
- `backend/src/main/java/com/sonrisa/documents/issuance/` (7): DocumentDeliveryService.java, DocumentPdfService.java, DocumentRepository.java, DocumentService.java, FidelityPdfService.java, PatientDocumentController.java, SigningService.java
- `backend/src/main/java/com/sonrisa/documents/overlay/` (12): FieldFiller.java, FieldLocationException.java, FieldLocator.java, FieldMapConfig.java, FieldPlacement.java, FieldValueException.java, GeometryExtractor.java, OverlayVerifier.java, PageGeometry.java, PdfFieldWriter.java, PdfSignatureWriter.java, SignatureArea.java
- `backend/src/main/java/com/sonrisa/documents/professional/` (4): PendingLinkProfessionalResolver.java, ProfessionalLookup.java, ProfessionalProfileResolver.java, VerifiedProfessional.java
- `backend/src/main/resources/documents/` (1): field-manifest.json
- `backend/src/main/resources/fonts/` (2): LiberationSans-LICENSE.txt, LiberationSans-Regular.ttf
- `backend/src/test/java/com/sonrisa/documents/conversion/` (2): LibreOfficeConverterTest.java, MinimalDocx.java
- `backend/src/test/java/com/sonrisa/documents/issuance/` (7): ClinicFormatsSignedFlowTest.java, DocumentStorageIntegrityIntegrationTest.java, FidelityAuditIntegrationTest.java, FidelityPdfIntegrationTest.java, FidelitySecurityIntegrationTest.java, FidelitySigningLinkExpiryIntegrationTest.java, ProfessionalProfileIntegrationTest.java
- `backend/src/test/java/com/sonrisa/documents/overlay/` (4): ClinicFormatsFidelityTest.java, FieldFillerTest.java, SignatureAreaTest.java, SyntheticFormPdf.java
- `backend/src/test/java/com/sonrisa/support/` (3): AbstractIntegrationTest.java, SyntheticFidelityConfig.java, SyntheticProfessionalConfig.java
- `frontend/src/app/features/documents/` (2): document.models.ts, documents-api.service.ts
- `frontend/src/app/features/documents/patient/` (2): new-document.page.ts, patient-documents.spec.ts
- `odd/tasks/` (1): documentos-fidelidad-pendientes.md

**24. `b415d0e` feat(clinic): prevent duplicate active professional licenses** (3)

- `backend/src/main/java/com/sonrisa/clinic/application/` (1): ClinicService.java
- `backend/src/main/java/com/sonrisa/clinic/persistence/` (1): ClinicRepository.java
- `backend/src/test/java/com/sonrisa/clinic/` (1): ProfessionalLicenseIntegrationTest.java

**25. `859e2a9` feat(documents): link issuance to verified clinic professionals** (21)

- `backend/src/main/java/com/sonrisa/audit/domain/` (1): AuditEventType.java
- `backend/src/main/java/com/sonrisa/clinic/application/` (1): ProfessionalLinkService.java
- `backend/src/main/java/com/sonrisa/clinic/persistence/` (1): ProfessionalLinkRepository.java
- `backend/src/main/java/com/sonrisa/clinic/web/` (1): ProfessionalLinkController.java
- `backend/src/main/java/com/sonrisa/documents/issuance/` (2): DocumentService.java, SigningService.java
- `backend/src/main/java/com/sonrisa/documents/professional/` (6): LinkedProfessionalResolver.java, LinkedProfessionalSnapshots.java, PendingLinkProfessionalResolver.java, ProfessionalLookup.java, ProfessionalSnapshots.java, VerifiedProfessional.java
- `backend/src/main/resources/db/migration/` (1): V16__professional_link.sql
- `backend/src/test/java/com/sonrisa/audit/` (1): AuditIntegrationTest.java
- `backend/src/test/java/com/sonrisa/clinic/` (1): ProfessionalLinkServiceIntegrationTest.java
- `backend/src/test/java/com/sonrisa/documents/` (3): DocumentIntegrityV15MigrationTest.java, ProfessionalLinkSchemaIntegrationTest.java, ProfessionalLinkV16MigrationTest.java
- `backend/src/test/java/com/sonrisa/documents/issuance/` (1): LinkedProfessionalFlowIntegrationTest.java
- `backend/src/test/java/com/sonrisa/identity/` (1): AuthIntegrationTest.java
- `backend/src/test/java/com/sonrisa/support/` (1): SyntheticProfessionalConfig.java

**26. `fbad122` feat(clinical): assign a permanent clinical record number (V17)** (13)

- `backend/src/main/java/com/sonrisa/clinical/core/application/` (1): ClinicalRecordService.java
- `backend/src/main/java/com/sonrisa/clinical/core/domain/` (1): ClinicalViews.java
- `backend/src/main/java/com/sonrisa/clinical/core/persistence/` (1): ClinicalRecordRepository.java
- `backend/src/main/java/com/sonrisa/clinical/core/web/` (1): ClinicalRecordController.java
- `backend/src/main/resources/db/migration/` (1): V17__clinical_record_number.sql
- `backend/src/test/java/com/sonrisa/clinical/core/` (1): ClinicalRecordNumberTest.java
- `backend/src/test/java/com/sonrisa/documents/` (1): ClinicalRecordNumberV17MigrationTest.java
- `frontend/src/app/features/clinical/` (2): clinical-record.api.ts, clinical-record.models.ts
- `frontend/src/app/features/clinical/core/` (4): clinical-fixtures.ts, clinical-record.page.html, summary-section.component.spec.ts, summary-section.component.ts

**27. `e0360c6` feat(documents): add immutable template fidelity assets schema (V18)** (2)

- `backend/src/main/resources/db/migration/` (1): V18__template_fidelity_assets.sql
- `backend/src/test/java/com/sonrisa/documents/` (1): TemplateFidelityV18MigrationTest.java

**28. `d88140a` feat(documents): add the registered filled copy schema (V19)** (2)

- `backend/src/main/resources/db/migration/` (1): V19__document_filled_copy.sql
- `backend/src/test/java/com/sonrisa/documents/` (1): FilledCopyV19MigrationTest.java

**29. `9dd3f41` feat(documents): template fidelity assets, clinical selections and signer areas** (22)

- `backend/src/main/java/com/sonrisa/audit/domain/` (1): AuditEventType.java
- `backend/src/main/java/com/sonrisa/documents/fidelity/` (5): BasePdfProvider.java, ConvertingBasePdfProvider.java, FieldMapProvider.java, TemplateFidelityRepository.java, TemplateFidelityService.java
- `backend/src/main/java/com/sonrisa/documents/issuance/` (1): SelectionRules.java
- `backend/src/main/java/com/sonrisa/documents/overlay/` (6): FieldFiller.java, FieldLocator.java, FieldMapConfig.java, OverlayVerifier.java, SelectionMarkWriter.java, SelectionPlacement.java
- `backend/src/main/java/com/sonrisa/documents/templates/` (3): SignatureAreaPolicy.java, TemplateController.java, TemplateService.java
- `backend/src/test/java/com/sonrisa/documents/issuance/` (2): DocumentTestSupport.java, SelectionRulesTest.java
- `backend/src/test/java/com/sonrisa/documents/overlay/` (1): SyntheticFormPdf.java
- `backend/src/test/java/com/sonrisa/documents/templates/` (2): SignatureAreaPolicyTest.java, TemplateApiIntegrationTest.java
- `backend/src/test/java/com/sonrisa/support/` (1): SyntheticFidelityConfig.java

**30. `6c94665` feat(documents): wire issuance to clinical numbers, fidelity, selections and filled copy** (17)

- `backend/src/main/java/com/sonrisa/documents/issuance/` (7): DocumentDeliveryService.java, DocumentPdfService.java, DocumentRepository.java, DocumentService.java, FidelityPdfService.java, PatientDocumentController.java, SigningService.java
- `backend/src/test/java/com/sonrisa/documents/` (1): ProfessionalLinkV16MigrationTest.java
- `backend/src/test/java/com/sonrisa/documents/issuance/` (9): ArchSuggestionFromPlanItemTest.java, ClinicFormatsD1D2Test.java, ClinicFormatsSignedFlowTest.java, FilledCopyTest.java, ProfessionalIdentityOriginTest.java, RecordNumberIssuanceTest.java, SignatureAreasIntegrationTest.java, SignatureStrokeValidationTest.java, TemplateFidelityAssetsTest.java

**31. `106a643` feat(documents): validate legal representative validity before signing (V21)** (6)

- `backend/src/main/java/com/sonrisa/audit/domain/` (1): AuditEventType.java
- `backend/src/main/java/com/sonrisa/documents/issuance/` (4): DocumentRepository.java, DocumentService.java, RepresentationGuard.java, SigningService.java
- `backend/src/test/java/com/sonrisa/documents/issuance/` (1): RepresentationValidityV21Test.java

**32. `050a5ba` feat(professionals): add the professionals screen and its navigation entry (H-02)** (9)

- `frontend/src/app/` (1): app.routes.ts
- `frontend/src/app/features/professionals/` (6): professionals-api.service.ts, professionals.models.ts, professionals.page.html, professionals.page.spec.ts, professionals.page.ts, professionals.routes.ts
- `frontend/src/app/features/shell/layout/` (1): shell.component.ts
- `frontend/src/` (1): styles.scss

**33. `0cbdeed` feat(documents): frontend for selections, fidelity review and filled copy** (15)

- `frontend/src/app/features/documents/` (2): document.models.ts, documents-api.service.ts
- `frontend/src/app/features/documents/patient/` (9): document-detail.page.html, document-detail.page.ts, document-selections.component.html, document-selections.component.scss, document-selections.component.spec.ts, document-selections.component.ts, new-document.page.ts, patient-documents.spec.ts, sign-sheet.component.ts
- `frontend/src/app/features/documents/templates/` (4): version-review.page.html, version-review.page.scss, version-review.page.spec.ts, version-review.page.ts

**34. `9869ae2` feat(documents): show and enforce legal representative validity in the UI (V21)** (6)

- `frontend/src/app/features/documents/` (1): document.models.ts
- `frontend/src/app/features/documents/patient/` (5): document-detail.page.html, document-detail.page.scss, document-detail.page.ts, new-document.page.ts, patient-documents.spec.ts

**35. `9dfe6f0` docs(documents): record validation indexes and decisions for V16-V21** (11)

- `docs/evidencias/cierre-pendientes-v17-d1-d2/` (1): INDICE.md
- `docs/evidencias/cierre-pendientes-v17-d1-d2/regresion/` (1): RESULTADOS.md
- `docs/evidencias/cierre-v18-v19/` (1): INDICE.md
- `docs/evidencias/cierre-v18-v19/datos/` (2): escenario1_arcada.md, escenario2_numero_fisico_legado.md
- `docs/evidencias/v16-documentos/` (2): INDICE.md, MANUAL_Documentos_Firmas_V16.md
- `docs/evidencias/v17-d1-d2-chrome/` (1): INDICE.md
- `docs/evidencias/v18-persistencia-mapas/` (1): INDICE.md
- `docs/evidencias/v21-vigencia-representantes/` (1): INDICE.md
- `odd/tasks/` (1): documentos-fidelidad-pendientes.md

**36. `6b1289a` chore(git): exclude local document evidence** (1)

- `(raíz)/` (1): .gitignore

**37. `7d50f66` chore(tools): add reusable PDF comparison utility** (1)

- `tools/` (1): comparar_pdf.py

**38. `15ebf2b` feat(documents): implement professional approval before signing** (27)

- `backend/src/main/java/com/sonrisa/audit/domain/` (1): AuditEventType.java
- `backend/src/main/java/com/sonrisa/documents/issuance/` (4): DocumentApprovalService.java, DocumentService.java, PatientDocumentController.java, SigningService.java
- `backend/src/test/java/com/sonrisa/documents/issuance/` (10): DocumentApprovalV22Test.java, DocumentStorageIntegrityIntegrationTest.java, DocumentTestSupport.java, FidelityAuditIntegrationTest.java, FidelityPdfIntegrationTest.java, FidelitySecurityIntegrationTest.java, FidelitySigningLinkExpiryIntegrationTest.java, FilledCopyTest.java, LinkedProfessionalFlowIntegrationTest.java, SignatureStrokeValidationTest.java
- `docs/evidencias/v22-aprobacion-previa/` (1): INDICE.md
- `frontend/src/app/features/documents/` (2): document.models.ts, documents-api.service.ts
- `frontend/src/app/features/documents/patient/` (8): document-approval.component.html, document-approval.component.scss, document-approval.component.spec.ts, document-approval.component.ts, document-detail.page.html, document-detail.page.ts, document-status.ts, patient-documents.spec.ts
- `odd/tasks/` (1): v22-aprobacion-previa.md

**39. `90f5a78` feat(documents): integrate documents with clinical records and treatment plans** (29)

- `backend/src/main/java/com/sonrisa/audit/domain/` (1): AuditEventType.java
- `backend/src/main/java/com/sonrisa/documents/issuance/` (4): DocumentLinkPolicy.java, DocumentRepository.java, DocumentService.java, PatientDocumentController.java
- `backend/src/main/java/com/sonrisa/documents/rules/` (1): DocumentRuleService.java
- `backend/src/main/java/com/sonrisa/documents/templates/` (1): TemplateService.java
- `backend/src/test/java/com/sonrisa/documents/issuance/` (1): DocumentLinksV23Test.java
- `docs/evidencias/v23-documentos-historia-plan/` (1): INDICE.md
- `frontend/src/app/features/clinical/core/` (3): clinical-record.page.html, clinical-record.page.spec.ts, clinical-record.page.ts
- `frontend/src/app/features/clinical/plans/` (7): plan-item-form.component.html, plan-item-form.component.scss, plan-item-form.component.ts, plans-section.component.html, plans-section.component.scss, plans-section.component.spec.ts, plans-section.component.ts
- `frontend/src/app/features/documents/` (2): document.models.ts, documents-api.service.ts
- `frontend/src/app/features/documents/patient/` (7): document-status.ts, linked-documents.component.html, linked-documents.component.scss, linked-documents.component.spec.ts, linked-documents.component.ts, new-document.page.ts, patient-documents.spec.ts
- `odd/tasks/` (1): v23-documentos-historia-plan.md

**40. `6820434` feat(db): add V20 orthodontic clinical values migration** (4)

- `backend/src/main/resources/db/migration/` (1): V20__orthodontic_clinical_values.sql
- `backend/src/test/java/com/sonrisa/clinical/orthodontics/` (2): OrthodonticsV20MigrationTest.java, OrthodonticsV20SchemaTest.java
- `backend/src/test/java/com/sonrisa/documents/` (1): FilledCopyV19MigrationTest.java

**41. `485caf4` feat(clinical): add orthodontic values with provenance and individual confirmation** (13)

- `backend/src/main/java/com/sonrisa/audit/domain/` (1): AuditEventType.java
- `backend/src/main/java/com/sonrisa/clinical/orthodontics/application/` (4): OrthodonticDocumentValues.java, OrthodonticRules.java, OrthodonticSettings.java, OrthodonticValueService.java
- `backend/src/main/java/com/sonrisa/clinical/orthodontics/domain/` (2): OrthodonticField.java, OrthodonticViews.java
- `backend/src/main/java/com/sonrisa/clinical/orthodontics/persistence/` (1): ClinicalValueRepository.java
- `backend/src/main/java/com/sonrisa/clinical/orthodontics/web/` (1): OrthodonticController.java
- `backend/src/main/resources/` (1): application.properties
- `backend/src/test/java/com/sonrisa/clinical/orthodontics/` (3): OrthodonticsTestSupport.java, OrthodonticsV20ApiTest.java, OrthodonticsV20ConfiguredApiTest.java

**42. `441a601` feat(documents): freeze orthodontic values at issue and add them to the V22 fingerprint** (8)

- `backend/src/main/java/com/sonrisa/documents/issuance/` (4): DocumentApprovalService.java, DocumentService.java, FidelityPdfService.java, PatientDocumentController.java
- `backend/src/test/java/com/sonrisa/documents/issuance/` (4): OrthodonticsMapCandidateExperimentTest.java, OrthodonticsV20FingerprintTest.java, OrthodonticsV20IssuanceTest.java, OrthodonticsV20Support.java

**43. `aafe496` feat(frontend): add orthodontics tab and frozen values in the document detail** (15)

- `frontend/src/app/features/clinical/core/` (3): clinical-record.page.html, clinical-record.page.spec.ts, clinical-record.page.ts
- `frontend/src/app/features/clinical/orthodontics/` (6): orthodontics-api.service.ts, orthodontics-section.component.html, orthodontics-section.component.scss, orthodontics-section.component.spec.ts, orthodontics-section.component.ts, orthodontics.models.ts
- `frontend/src/app/features/documents/` (2): document.models.ts, documents-api.service.ts
- `frontend/src/app/features/documents/patient/` (4): document-detail.page.html, document-detail.page.ts, document-selections.component.spec.ts, patient-documents.spec.ts

**44. `9aa7ecd` test(frontend): stabilize version-review spec by waiting on the FileReader** (1)

- `frontend/src/app/features/documents/templates/` (1): version-review.page.spec.ts

**45. `f4f0d67` docs(v20): add technical preparation, task log and evidence index** (4)

- `docs/evidencias/v20-datos-clinicos-ortodoncia/` (1): INDICE.md
- `docs/evidencias/v20-datos-clinicos-ortodoncia/experimento/` (1): RESULTS.md
- `docs/evidencias/v20-preparacion/` (1): PREPARACION_TECNICA.md
- `odd/tasks/` (1): v20-datos-ortodoncia.md

**46. `a5a2910` feat(finance): add shared conventions, money handling, audit events and settings** (19)

- `backend/src/main/java/com/sonrisa/audit/domain/` (1): AuditEventType.java
- `backend/src/main/java/com/sonrisa/finance/shared/` (10): CashLedger.java, FinanceAudit.java, FinanceClock.java, FinanceException.java, FinanceExceptionHandler.java, FinanceMoney.java, FinanceSettings.java, FinanceText.java, IdempotencyGuard.java, PaymentMethodLookup.java
- `backend/src/main/java/com/sonrisa/identity/security/` (1): SecurityConfig.java
- `backend/src/main/resources/` (1): application.properties
- `backend/src/test/java/com/sonrisa/finance/` (2): FinanceMoneyTest.java, FinanceTestSupport.java
- `docs/finanzas/` (1): AUDITORIA_MODULO_FINANCIERO.md
- `frontend/src/app/shared/util/` (2): money.spec.ts, money.ts
- `odd/tasks/` (1): modulo-financiero.md

**47. `71e290b` feat(finance): add tariffs with history, service categories, work orders and shared finance contracts** (48)

- `backend/src/main/java/com/sonrisa/catalog/application/` (2): CatalogService.java, TariffService.java
- `backend/src/main/java/com/sonrisa/catalog/persistence/` (1): ServiceFinanceRepository.java
- `backend/src/main/java/com/sonrisa/catalog/web/` (2): ServiceController.java, TariffController.java
- `backend/src/main/java/com/sonrisa/finance/catalog/application/` (1): ServiceCategoryService.java
- `backend/src/main/java/com/sonrisa/finance/catalog/persistence/` (1): ServiceCategoryRepository.java
- `backend/src/main/java/com/sonrisa/finance/catalog/web/` (1): ServiceCategoryController.java
- `backend/src/main/java/com/sonrisa/finance/orders/application/` (3): DeliveryPolicy.java, OrderPaymentsPort.java, OrderService.java
- `backend/src/main/java/com/sonrisa/finance/orders/domain/` (3): OrderStatus.java, OrderViews.java, PaymentsDisposition.java
- `backend/src/main/java/com/sonrisa/finance/orders/persistence/` (1): OrderRepository.java
- `backend/src/main/java/com/sonrisa/finance/orders/web/` (1): OrderController.java
- `backend/src/main/resources/db/migration/` (2): V21__finance_tariffs_and_categories.sql, V22__work_orders.sql
- `backend/src/test/java/com/sonrisa/clinical/orthodontics/` (1): OrthodonticsV20MigrationTest.java
- `backend/src/test/java/com/sonrisa/finance/` (4): FinanceAuthorizationTest.java, FinanceV21V22MigrationTest.java, OrderApiTest.java, TariffApiTest.java
- `backend/src/test/java/com/sonrisa/finance/orders/application/` (1): DeliveryPolicyTest.java
- `frontend/src/app/features/finance/account/` (1): patient-account.page.scss
- `frontend/src/app/features/finance/config/` (4): expense-categories.component.ts, finance-config.page.html, finance-config.page.spec.ts, finance-config.page.ts
- `frontend/src/app/features/finance/` (12): finance-api.service.spec.ts, finance-api.service.ts, finance-costs.models.ts, finance-fixtures.ts, finance-index.page.spec.ts, finance-index.page.ts, finance-labels.ts, finance.models.ts, finance.shared.scss, order-form.component.html, order-form.component.spec.ts, order-form.component.ts
- `frontend/src/app/features/services/` (7): service-tariffs.component.spec.ts, service-tariffs.component.ts, service.models.ts, services-api.service.ts, services.page.html, services.page.spec.ts, services.page.ts

**48. `380d1d8` feat(finance): add payments, allocations, reversals, refunds, cash ledger and balance verification** (27)

- `backend/src/main/java/com/sonrisa/finance/payments/application/` (3): OrderPaymentsAdapter.java, PaymentMethodService.java, PaymentService.java
- `backend/src/main/java/com/sonrisa/finance/payments/domain/` (1): PaymentViews.java
- `backend/src/main/java/com/sonrisa/finance/payments/persistence/` (1): PaymentRepository.java
- `backend/src/main/java/com/sonrisa/finance/payments/web/` (2): PaymentController.java, PaymentMethodController.java
- `backend/src/main/resources/db/migration/` (1): V23__payments.sql
- `backend/src/test/java/com/sonrisa/finance/` (6): FinanceV23MigrationTest.java, OrderCancellationWithPaymentsTest.java, PaymentApiTest.java, PaymentAuthorizationTest.java, PaymentSchemaTest.java, PaymentTestSupport.java
- `frontend/src/app/features/finance/account/` (3): patient-account.page.html, patient-account.page.spec.ts, patient-account.page.ts
- `frontend/src/app/features/finance/` (7): credit-form.component.ts, payment-form.component.html, payment-form.component.spec.ts, payment-form.component.ts, reason-dialog.component.ts, receipt-sheet.component.ts, refund-form.component.ts
- `frontend/src/app/features/patients/` (3): patient-detail.page.html, patient-detail.page.spec.ts, patient-detail.page.ts

**49. `8ded766` feat(finance): add expenses and expense categories** (16)

- `backend/src/main/java/com/sonrisa/finance/expenses/application/` (1): ExpenseService.java
- `backend/src/main/java/com/sonrisa/finance/expenses/domain/` (1): ExpenseViews.java
- `backend/src/main/java/com/sonrisa/finance/expenses/persistence/` (1): ExpenseRepository.java
- `backend/src/main/java/com/sonrisa/finance/expenses/web/` (2): ExpenseCategoryController.java, ExpenseController.java
- `backend/src/main/resources/db/migration/` (1): V24__expenses.sql
- `backend/src/test/java/com/sonrisa/finance/` (5): AmountValidationTest.java, ExpenseApiTest.java, ExpenseLabTestSupport.java, IdempotencyMismatchTest.java, OrderLogAndTariffSeparationTest.java
- `frontend/src/app/features/finance/expenses/` (4): expenses.page.html, expenses.page.scss, expenses.page.spec.ts, expenses.page.ts
- `frontend/src/app/features/finance/` (1): finance-costs-api.service.spec.ts

**50. `0eca370` feat(finance): add laboratories, lab orders and lab payments** (25)

- `backend/src/main/java/com/sonrisa/finance/labs/application/` (3): LabOrderService.java, LabPaymentService.java, LaboratoryService.java
- `backend/src/main/java/com/sonrisa/finance/labs/domain/` (1): LabViews.java
- `backend/src/main/java/com/sonrisa/finance/labs/persistence/` (1): LabRepository.java
- `backend/src/main/java/com/sonrisa/finance/labs/web/` (3): LabOrderController.java, LabPaymentController.java, LaboratoryController.java
- `backend/src/main/resources/db/migration/` (1): V25__laboratories.sql
- `backend/src/test/java/com/sonrisa/finance/` (4): ExpenseLabSchemaTest.java, FinanceV24V25MigrationTest.java, LabPaymentHistoryTest.java, LaboratoryApiTest.java
- `frontend/src/app/features/finance/labs/` (9): lab-payment-form.component.ts, laboratories.page.html, laboratories.page.spec.ts, laboratories.page.ts, laboratory-detail.page.html, laboratory-detail.page.spec.ts, laboratory-detail.page.ts, order-labs.component.spec.ts, order-labs.component.ts
- `frontend/src/app/features/finance/orders/` (3): order-detail.page.html, order-detail.page.spec.ts, order-detail.page.ts

**51. `ca060df` feat(finance): add management reports with Excel export, routes and menu** (24)

- `backend/src/main/java/com/sonrisa/finance/reports/application/` (3): ReportService.java, ReportTable.java, XlsxWriter.java
- `backend/src/main/java/com/sonrisa/finance/reports/domain/` (1): ReportViews.java
- `backend/src/main/java/com/sonrisa/finance/reports/persistence/` (1): ReportRepository.java
- `backend/src/main/java/com/sonrisa/finance/reports/web/` (1): ReportController.java
- `backend/src/main/resources/db/migration/` (1): V26__finance_reports.sql
- `backend/src/test/java/com/sonrisa/audit/` (1): AuditIntegrationTest.java
- `backend/src/test/java/com/sonrisa/finance/` (3): FinanceSchemaTest.java, ReportApiTest.java, ReportOutflowPermissionsTest.java
- `backend/src/test/java/com/sonrisa/finance/reports/` (1): XlsxWriterTest.java
- `backend/src/test/java/com/sonrisa/identity/` (1): AuthIntegrationTest.java
- `docs/evidencias/modulo-financiero-validacion/` (1): RESULTADOS.md
- `frontend/src/app/` (1): app.routes.ts
- `frontend/src/app/features/finance/` (1): finance.routes.ts
- `frontend/src/app/features/finance/reports/` (6): finance-reports-api.service.ts, finance-reports.models.ts, finance-reports.page.html, finance-reports.page.scss, finance-reports.page.spec.ts, finance-reports.page.ts
- `frontend/src/app/features/shell/layout/` (2): shell.component.spec.ts, shell.component.ts

**52. `688a301` feat(ui): add design system with Inter typography, tokens and shared components** (12)

- `frontend/public/fonts/inter/` (5): OFL.txt, inter-latin-400-normal.woff2, inter-latin-500-normal.woff2, inter-latin-600-normal.woff2, inter-latin-700-normal.woff2
- `frontend/src/app/shared/ui/` (6): icon.component.ts, sheet.component.ts, signature-pad.component.ts, state-message.component.ts, status-badge.component.ts, sticky-actions.component.ts
- `frontend/src/` (1): styles.scss

**53. `4ac7f11` feat(ui): redesign screens with responsive layouts and accessibility fixes** (38)

- `frontend/src/app/features/agenda/` (6): agenda.page.scss, appointment-card.component.ts, appointment-detail.page.scss, calendar-grid.component.scss, calendar-grid.component.ts, calendar-month.component.scss
- `frontend/src/app/features/auth/change-password/` (1): change-password.page.scss
- `frontend/src/app/features/auth/login/` (1): login.page.scss
- `frontend/src/app/features/clinical/core/` (7): anamnesis-section.component.ts, clinical-entries-section.component.ts, clinical-record.page.scss, encounter-panel.component.scss, encounters-section.component.ts, summary-section.component.ts, timeline-section.component.ts
- `frontend/src/app/features/clinical/diagnoses/` (1): diagnoses-section.component.scss
- `frontend/src/app/features/clinical/odontogram/` (2): odontogram-section.component.scss, odontogram.component.scss
- `frontend/src/app/features/clinical/orthodontics/` (1): orthodontics-section.component.scss
- `frontend/src/app/features/clinical/plans/` (1): plans-section.component.scss
- `frontend/src/app/features/dashboard/` (1): dashboard.page.scss
- `frontend/src/app/features/documents/patient/` (7): document-approval.component.scss, document-detail.page.scss, document-selections.component.scss, linked-documents.component.html, linked-documents.component.scss, new-document.page.ts, sign-sheet.component.ts
- `frontend/src/app/features/documents/templates/` (2): version-review.page.html, version-review.page.scss
- `frontend/src/app/features/finance/account/` (1): patient-account.page.scss
- `frontend/src/app/features/finance/expenses/` (1): expenses.page.scss
- `frontend/src/app/features/finance/` (1): finance-index.page.ts
- `frontend/src/app/features/finance/reports/` (1): finance-reports.page.scss
- `frontend/src/app/features/patients/` (2): patient-detail.page.html, patient-detail.page.ts
- `frontend/src/app/features/services/` (1): services.page.ts
- `frontend/src/app/features/shell/layout/` (1): shell.component.scss

**54. `4d0ea92` feat(ui): redesign main panel with compact sidebar, KPIs and user menu** (3)

- `frontend/src/app/features/dashboard/` (1): dashboard.page.scss
- `frontend/src/app/features/shell/layout/` (1): shell.component.scss
- `frontend/src/` (1): styles.scss

**55. `e595eca` feat(ui): redesign professionals, document templates and services screens** (6)

- `frontend/src/app/features/documents/templates/` (2): catalog.page.html, catalog.page.ts
- `frontend/src/app/features/professionals/` (2): professionals.page.html, professionals.page.ts
- `frontend/src/app/features/services/` (2): services.page.html, services.page.ts

**56. `0ee3bd1` test(identity): add role matrix for user, role, professional and link administration** (1)

- `backend/src/test/java/com/sonrisa/identity/` (1): AdminRoleMatrixIntegrationTest.java

**57. `56ca36f` feat(admin): add user and role administration with professional link visibility** (9)

- `frontend/src/app/` (1): app.routes.ts
- `frontend/src/app/features/admin/` (7): admin-api.service.ts, admin.models.ts, admin.routes.ts, roles.page.spec.ts, roles.page.ts, users.page.spec.ts, users.page.ts
- `frontend/src/app/features/shell/layout/` (1): shell.component.ts

**58. `fe53c51` feat(messaging): add WhatsApp phase 1 outbox infrastructure with simulated provider** (44)

- `backend/src/main/java/com/sonrisa/agenda/application/` (1): AppointmentService.java
- `backend/src/main/java/com/sonrisa/audit/domain/` (1): AuditEventType.java
- `backend/src/main/java/com/sonrisa/identity/security/` (1): SecurityConfig.java
- `backend/src/main/java/com/sonrisa/messaging/application/` (4): MessagingJob.java, MessagingService.java, OutboxDispatcher.java, PhoneNormalizer.java
- `backend/src/main/java/com/sonrisa/messaging/domain/` (8): MessageKind.java, MessageStatus.java, MessageTemplate.java, MessagingSettings.java, OutboundMessage.java, ProviderKind.java, StatusChange.java, WhatsAppConnection.java
- `backend/src/main/java/com/sonrisa/messaging/persistence/` (1): MessagingRepository.java
- `backend/src/main/java/com/sonrisa/messaging/port/` (3): MessagingProvider.java, OutboundRequest.java, SendResult.java
- `backend/src/main/java/com/sonrisa/messaging/provider/` (2): SimulatedProvider.java, WhatsAppCloudProvider.java
- `backend/src/main/java/com/sonrisa/messaging/web/` (1): MessagingController.java
- `backend/src/main/java/com/sonrisa/patient/application/` (1): PatientService.java
- `backend/src/main/java/com/sonrisa/shared/messaging/` (1): AppointmentMessageEvent.java
- `backend/src/main/resources/` (1): application.properties
- `backend/src/main/resources/db/migration/` (1): V27__whatsapp_messaging.sql
- `backend/src/test/java/com/sonrisa/audit/` (1): AuditIntegrationTest.java
- `backend/src/test/java/com/sonrisa/identity/` (1): AuthIntegrationTest.java
- `backend/src/test/java/com/sonrisa/messaging/` (3): MessagingOutboxIntegrationTest.java, MessagingSecurityIntegrationTest.java, MessagingTestSupport.java
- `backend/src/test/java/com/sonrisa/messaging/application/` (1): PhoneNormalizerTest.java
- `docs/integraciones/` (1): WHATSAPP_ARQUITECTURA_TECNICA.md
- `frontend/src/app/` (1): app.routes.ts
- `frontend/src/app/features/messaging/` (8): connection-panel.component.ts, history-panel.component.ts, messaging-api.service.ts, messaging.models.ts, settings-panel.component.ts, templates-panel.component.ts, whatsapp.page.spec.ts, whatsapp.page.ts
- `frontend/src/app/features/shell/layout/` (1): shell.component.ts
- `odd/tasks/` (1): whatsapp-phase1.md

**59. `ddcf592` fix(agenda): report a deadlock on overlapping reservations as slot taken** (2)

- `backend/src/main/java/com/sonrisa/agenda/application/` (1): AppointmentService.java
- `backend/src/test/java/com/sonrisa/agenda/application/` (1): AppointmentSlotRaceTest.java

**60. `25fd2f1` fix(documents): distinguish inline viewing from download of PDFs** (9)

- `backend/src/main/java/com/sonrisa/audit/domain/` (1): AuditEventType.java
- `backend/src/main/java/com/sonrisa/documents/issuance/` (2): DocumentDeliveryService.java, PatientDocumentController.java
- `backend/src/test/java/com/sonrisa/documents/issuance/` (1): DocumentDeliveryIntegrationTest.java
- `frontend/src/app/features/documents/` (1): documents-api.service.ts
- `frontend/src/app/features/documents/patient/` (4): document-detail.page.ts, linked-documents.component.spec.ts, linked-documents.component.ts, patient-documents.spec.ts

**61. `2796229` fix(documents): show the review gate as met on signed documents** (2)

- `backend/src/main/java/com/sonrisa/documents/issuance/` (1): DocumentApprovalService.java
- `backend/src/test/java/com/sonrisa/documents/issuance/` (1): DocumentApprovalV22Test.java

**62. `0f473e0` docs(audit): add document module closure report** (1)

- `docs/auditorias/` (1): CIERRE_MODULO_DOCUMENTOS.md

**63. `2d4dc91` docs(audit): add complete dental document catalog and inventory** (2)

- `docs/auditorias/` (2): CATALOGO_DOCUMENTAL_CONSULTORIO.md, INVENTARIO_Y_VALIDACION_DOCUMENTOS_CONSULTORIO.md

**64. `2374e57` feat(documents): assess signature areas without throwing and flag unmeasurable ones for manual review** (5)

- `backend/src/main/java/com/sonrisa/documents/fidelity/` (1): TemplateFidelityService.java
- `backend/src/main/java/com/sonrisa/documents/overlay/` (3): FieldFiller.java, FieldLocator.java, SignatureAssessment.java
- `backend/src/test/java/com/sonrisa/documents/overlay/` (1): SignatureAssessmentTest.java

**65. `4734b0b` feat(documents): classify imported fields, signers, dates and selections; keep field keys stable across versions** (17)

- `backend/src/main/java/com/sonrisa/documents/importer/` (8): DateBlanks.java, DocxConverter.java, DocxImporter.java, FieldClassifier.java, ImportReview.java, ImportedTemplate.java, PlainLines.java, SelectionScanner.java
- `backend/src/main/java/com/sonrisa/documents/templates/` (1): TemplateService.java
- `backend/src/main/resources/documents/` (1): field-manifest.json
- `backend/src/test/java/com/sonrisa/documents/importer/` (2): DocxImporterKeyStabilityTest.java, DocxImporterReviewTest.java
- `backend/src/test/java/com/sonrisa/documents/issuance/` (2): DocumentIssuanceIntegrationTest.java, DocumentTestSupport.java
- `backend/src/test/java/com/sonrisa/documents/templates/` (3): ClinicFormatsImporterReportTest.java, ClinicFormatsSignerMatrixTest.java, TemplateApiIntegrationTest.java

**66. `8fd1668` feat(documents): show the importer review in the template version screen** (12)

- `backend/src/main/java/com/sonrisa/documents/templates/` (1): TemplateController.java
- `backend/src/test/java/com/sonrisa/documents/templates/` (1): TemplateApiIntegrationTest.java
- `frontend/src/app/features/documents/` (2): document.models.ts, documents-api.service.ts
- `frontend/src/app/features/documents/templates/` (8): import-review-panel.component.html, import-review-panel.component.scss, import-review-panel.component.spec.ts, import-review-panel.component.ts, version-review.page.html, version-review.page.scss, version-review.page.spec.ts, version-review.page.ts

**67. `3755bd0` docs(audit): document the importer improvement and stabilization phases** (1)

- `docs/auditorias/` (1): MEJORA_IMPORTADOR_DOCUMENTAL.md

**68. `b049ce3` docs(audit): add functional validation report for documents module** (1)

- `docs/auditorias/` (1): VALIDACION_FUNCIONAL_MODULO_DOCUMENTOS.md

**69. `443dfa9` feat(messaging): integrate Meta Cloud API provider and secure webhooks** (25)

- `backend/src/main/java/com/sonrisa/identity/security/` (1): SecurityConfig.java
- `backend/src/main/java/com/sonrisa/messaging/application/` (5): MessagingService.java, MetaTemplateStatus.java, OutboxDispatcher.java, TemplateVariables.java, WhatsAppWebhookService.java
- `backend/src/main/java/com/sonrisa/messaging/persistence/` (1): MessagingRepository.java
- `backend/src/main/java/com/sonrisa/messaging/port/` (2): MessagingProvider.java, SendResult.java
- `backend/src/main/java/com/sonrisa/messaging/provider/` (4): MetaCloudConfig.java, MetaErrorClassifier.java, MetaGraphClient.java, WhatsAppCloudProvider.java
- `backend/src/main/java/com/sonrisa/messaging/web/` (2): MessagingController.java, WhatsAppWebhookController.java
- `backend/src/main/java/com/sonrisa/patient/application/` (2): PatientService.java, PrivacyService.java
- `backend/src/main/java/com/sonrisa/patient/persistence/` (2): PatientRepository.java, PrivacyRepository.java
- `backend/src/main/resources/` (1): application.properties
- `backend/src/main/resources/db/migration/` (1): V28__whatsapp_meta_cloud.sql
- `backend/src/test/java/com/sonrisa/messaging/` (2): MetaCloudIntegrationTest.java, MetaMockServer.java
- `backend/src/test/java/com/sonrisa/messaging/application/` (1): TemplateVariablesTest.java
- `backend/src/test/java/com/sonrisa/messaging/provider/` (1): MetaCloudProviderUnitTest.java

**70. `702b113` feat(messaging): add Meta connection and template management controls** (4)

- `frontend/src/app/features/messaging/` (4): connection-panel.component.ts, messaging-api.service.ts, messaging.models.ts, whatsapp.page.spec.ts

**71. `3f311e4` docs(messaging): document Meta Cloud API integration and setup** (2)

- `docs/integraciones/` (1): WHATSAPP_FASE2_META_CLOUD_API.md
- `odd/tasks/` (1): whatsapp-phase2.md

**72. `ccea030` docs(messaging): document Meta Cloud API readiness and setup checklist** (2)

- `docs/integraciones/` (1): WHATSAPP_FASE2_1_PREPARACION_META.md
- `odd/tasks/` (1): whatsapp-phase2.md

**73. `8e16a12` feat(messaging): harden Meta correlation and webhook handling** (16)

- `backend/src/main/java/com/sonrisa/messaging/application/` (2): MessagingService.java, WhatsAppWebhookService.java
- `backend/src/main/java/com/sonrisa/messaging/domain/` (2): MessageTemplate.java, TemplateLanguage.java
- `backend/src/main/java/com/sonrisa/messaging/persistence/` (1): MessagingRepository.java
- `backend/src/main/java/com/sonrisa/messaging/provider/` (2): MetaCloudConfig.java, MetaGraphClient.java
- `backend/src/main/java/com/sonrisa/messaging/web/` (1): MessagingController.java
- `backend/src/main/resources/` (1): application.properties
- `backend/src/main/resources/db/migration/` (1): V29__whatsapp_template_events.sql
- `backend/src/test/java/com/sonrisa/messaging/` (2): MetaCloudIntegrationTest.java, MetaCorrelationDataIntegrationTest.java
- `backend/src/test/java/com/sonrisa/messaging/application/` (1): TemplateLanguageTest.java
- `backend/src/test/java/com/sonrisa/messaging/provider/` (1): MetaCloudProviderUnitTest.java
- `frontend/src/app/features/messaging/` (2): messaging.models.ts, templates-panel.component.ts

**74. `4ff976c` feat(messaging): require explicit confirmation for uncertain retries** (6)

- `backend/src/main/java/com/sonrisa/messaging/application/` (1): MessagingService.java
- `backend/src/main/java/com/sonrisa/messaging/web/` (1): MessagingController.java
- `backend/src/test/java/com/sonrisa/messaging/` (1): MetaCloudIntegrationTest.java
- `frontend/src/app/features/messaging/` (3): history-panel.component.ts, messaging-api.service.ts, whatsapp.page.spec.ts

**75. `f987f09` docs(messaging): document WhatsApp phase 2.2 hardening** (3)

- `docs/integraciones/` (2): WHATSAPP_FASE2_2_HARDENING.md, WHATSAPP_FASE2_META_CLOUD_API.md
- `odd/tasks/` (1): whatsapp-phase2.md

**76. `5c2031c` feat(messaging): show effective messaging switches on the WhatsApp screen** (8)

- `backend/src/main/java/com/sonrisa/messaging/application/` (1): MessagingService.java
- `backend/src/main/java/com/sonrisa/messaging/web/` (1): MessagingController.java
- `backend/src/test/java/com/sonrisa/messaging/` (2): EffectiveConfigOverrideIntegrationTest.java, MessagingSecurityIntegrationTest.java
- `frontend/src/app/features/messaging/` (4): effective-config-panel.component.ts, messaging.models.ts, whatsapp.page.spec.ts, whatsapp.page.ts

**77. `08b2c36` docs(messaging): record V29 application and effective configuration validation** (1)

- `docs/integraciones/` (1): WHATSAPP_FASE2_2_HARDENING.md

**78. `418c081` test(backend): stop the full suite from exhausting PostgreSQL connections** (2)

- `backend/src/test/java/com/sonrisa/support/` (1): TestSchemaInitializer.java
- `backend/src/test/resources/` (1): application-test.properties

**79. `6bf1446` feat(agenda): record the patient's WhatsApp confirmation separately from the appointment status (V30)** (12)

- `backend/src/main/java/com/sonrisa/agenda/application/` (3): AppointmentService.java, AppointmentView.java, ConfirmationService.java
- `backend/src/main/java/com/sonrisa/agenda/domain/` (3): AppointmentConfirmation.java, ConfirmationStatus.java, ConfirmationSummary.java
- `backend/src/main/java/com/sonrisa/agenda/persistence/` (1): ConfirmationRepository.java
- `backend/src/main/java/com/sonrisa/agenda/web/` (1): AppointmentController.java
- `backend/src/main/java/com/sonrisa/audit/domain/` (1): AuditEventType.java
- `backend/src/main/resources/db/migration/` (1): V30__whatsapp_appointment_confirmation.sql
- `backend/src/test/java/com/sonrisa/agenda/application/` (1): AppointmentSlotRaceTest.java
- `backend/src/test/java/com/sonrisa/messaging/` (1): MetaCloudIntegrationTest.java

**80. `158a77f` feat(messaging): send confirmation requests with quick-reply buttons** (11)

- `backend/src/main/java/com/sonrisa/messaging/application/` (4): ConfirmationMessaging.java, ConfirmationPayload.java, MessagingService.java, OutboxDispatcher.java
- `backend/src/main/java/com/sonrisa/messaging/domain/` (2): MessageTemplate.java, MessagingSettings.java
- `backend/src/main/java/com/sonrisa/messaging/persistence/` (1): MessagingRepository.java
- `backend/src/main/java/com/sonrisa/messaging/port/` (1): OutboundRequest.java
- `backend/src/main/java/com/sonrisa/messaging/provider/` (1): MetaGraphClient.java
- `backend/src/main/java/com/sonrisa/messaging/web/` (1): MessagingController.java
- `backend/src/test/java/com/sonrisa/messaging/` (1): MessagingTestSupport.java

**81. `1a0304a` feat(messaging): apply button replies to the confirmation request** (2)

- `backend/src/main/java/com/sonrisa/messaging/application/` (2): ConfirmationReplyService.java, WhatsAppWebhookService.java

**82. `2914a8b` feat(messaging): schedule confirmation reminders without duplicating the legacy simulation** (6)

- `backend/src/main/java/com/sonrisa/agenda/application/` (2): ExternalReminderGate.java, ReminderService.java
- `backend/src/main/java/com/sonrisa/messaging/application/` (3): ConfirmationScheduler.java, MessagingJob.java, MessagingReminderGate.java
- `backend/src/test/java/com/sonrisa/messaging/` (1): ConfirmationFlowIntegrationTest.java

**83. `7cb1bf3` feat(agenda): show the patient's confirmation next to the appointment status** (7)

- `frontend/src/app/features/agenda/` (7): agenda-confirmation.spec.ts, agenda.models.ts, appointment-card.component.ts, appointment-confirmation.spec.ts, appointment-detail.page.html, appointment-detail.page.ts, testing.ts

**84. `14df7cf` feat(messaging): configure the additional reminder, response window and no-response action** (3)

- `frontend/src/app/features/messaging/` (3): messaging.models.ts, settings-panel.component.ts, whatsapp.page.spec.ts

**85. `6224204` docs(messaging): document WhatsApp confirmation and rejection of appointments** (2)

- `docs/integraciones/` (1): WHATSAPP_FASE3_CONFIRMACION_CITAS.md
- `odd/tasks/` (1): whatsapp-confirmacion-citas.md

**86. `2f67516` docs(messaging): update Meta connection guide for V30** (1)

- `docs/integraciones/` (1): WHATSAPP_FASE3_CONEXION_META_PRUEBAS.md

**87. `bfea902` docs(messaging): document Meta V30 template validation** (1)

- `docs/integraciones/` (1): WHATSAPP_FASE3_CONEXION_META_PRUEBAS.md


## Anexo B. Rutas de C01

- `.claude/skills/design-taste-frontend/` (2): LICENSE, SKILL.md
- `.claude/skills/design-taste-frontend/assets/fan/` (1): fan.js
- `.claude/skills/design-taste-frontend/assets/fonts/familjen-grotesk/` (3): OFL.txt, font.css, latin.woff2
- `.claude/skills/design-taste-frontend/assets/fonts/figtree/` (3): OFL.txt, font.css, latin.woff2
- `.claude/skills/design-taste-frontend/assets/fonts/instrument-sans/` (3): OFL.txt, font.css, latin.woff2
- `.claude/skills/design-taste-frontend/assets/fonts/public-sans/` (3): OFL.txt, font.css, latin.woff2
- `.claude/skills/design-taste-frontend/assets/lettering/anton/` (2): OFL.txt, latin.woff2
- `.claude/skills/design-taste-frontend/assets/lettering/bricolage-grotesque/` (2): OFL.txt, latin.woff2
- `.claude/skills/design-taste-frontend/assets/lettering/jost/` (2): OFL.txt, latin.woff2
- `.claude/skills/design-taste-frontend/assets/lettering/newsreader/` (2): OFL.txt, latin.woff2
- `.claude/skills/design-taste-frontend/assets/lettering/tenor-sans/` (2): OFL.txt, latin.woff2
- `.claude/skills/design-taste-frontend/assets/paper/` (2): paper.css, paper.js
- `.claude/skills/design-taste-frontend/assets/poster/anybody/` (2): OFL.txt, latin.woff2
- `.claude/skills/design-taste-frontend/library/` (2): directions.json, styles.json
- `.claude/skills/design-taste-frontend/references/` (1): writing.md
- `.claude/skills/design-taste-frontend/scripts/` (15): aperture.mjs, button.mjs, cast.mjs, direct.mjs, gradient.mjs, ink.mjs, layout.mjs, look.mjs, mascot.mjs, paint.mjs, poster.mjs, rates.mjs, sign.mjs, story.mjs, style.mjs
- `.claude/skills/design-taste-frontend/scripts/lib/` (106): aperture-mask.mjs, aperture-plate.mjs, aperture-studio.mjs, browser.mjs, button-actions.mjs, button-board.mjs, button-fit.mjs, button-ink.mjs, button-layout.mjs, button-shapes.mjs, button-source.mjs, carry-route.mjs, carry-sample.mjs, carry.mjs, cast-board.mjs, cast-light.mjs, cast-motion.mjs, cast-shape.mjs, cast-source.mjs, deadline.mjs, files.mjs, frame-desk.mjs, frame-engine.mjs, frame-sites.mjs, gradient-board.mjs, gradient-engine.mjs, help.mjs, ink-board.mjs, ink-screen.mjs, ink-source.mjs, layout-board.mjs, layout-engine.mjs, lettering-files.mjs, lettering-ink.mjs, lettering-lines.mjs, lettering-stack.mjs, lettering.mjs, light-arrival.mjs, light-css.mjs, light-layout.mjs, light-motion.mjs, light-optics.mjs, light-source.mjs, look-assets.mjs, look-motion.mjs, look-page.mjs, look-reflow.mjs, look-report.mjs, look-task.mjs, mascot-flight.mjs, mascot-fold.mjs, mascot-forest.mjs, mascot-marks.mjs, mascot-metal.mjs, mascot-player.mjs, mascot-rig.mjs, mascot-rive.mjs, mascot-routes.mjs, mascot-source.mjs, mascot-stage.mjs, mascot-studio.mjs, mascot-svg.mjs, mascot-swim.mjs, navigation.mjs, paint-board.mjs, paint-contrast.mjs, paint-css.mjs, paint-engine.mjs, paint-roles.mjs, paint-source.mjs, poster-engine.mjs, poster-fit.mjs, poster-page.mjs, poster-source.mjs, poster-studio.mjs, poster-words.mjs, proc.mjs, rates-css.mjs, rates-model.mjs, rates-view.mjs, serve.mjs, sheet-board.mjs, sheet-source.mjs, sign-board.mjs, sign-draw.mjs, sign-glyphs.mjs, sign-motion.mjs, sign-profile.mjs, sign-ruler.mjs, sign-source.mjs, sign-stamp.mjs, story-art.mjs, story-board.mjs, story-routes.mjs, story-sequence.mjs, story-shift.mjs, style-catalogue.mjs, style-export.mjs, style-folders.mjs, style-history.mjs, style-picture.mjs, style-random.mjs, style-type.mjs, words-board.mjs, words-fit.mjs, words-source.mjs
- `.claude/skills/design-taste-frontend/subskills/character/` (2): SKILL.md, drawing.md
- `.claude/skills/design-taste-frontend/subskills/index/` (1): SKILL.md
- `.claude/skills/design-taste-frontend/subskills/objects/` (1): SKILL.md
- `.claude/skills/design-taste-frontend/subskills/operations/` (1): SKILL.md
- `.claude/skills/design-taste-frontend/subskills/photographic/` (1): SKILL.md
- `.claude/skills/design-taste-frontend/subskills/print/` (1): SKILL.md
- `.claude/skills/design-taste-frontend/subskills/signal/` (1): SKILL.md
- `.claude/skills/design-taste-frontend/subskills/space/` (1): SKILL.md
- `.claude/skills/design-taste-frontend/subskills/type/` (1): SKILL.md
- `.claude/skills/design-taste-frontend/subskills/workspace/` (1): SKILL.md
- `(raíz)/` (1): skills-lock.json

## Anexo C. Rutas de C15 y C16

C15 contiene las carpetas `capturas-c2`, `capturas-r0` a `capturas-r3`, `capturas-r4`, `capturas-r4-1` a `capturas-r4-3` y `docs/seguridad/capturas`. C16 contiene las demás.

- `docs/seguridad/capturas/` (7): bloqueo-1024.webp, bloqueo-1440.webp, bloqueo-320.webp, bloqueo-375.webp, bloqueo-768.webp, sin-conexion-1440.webp, sin-conexion-320.webp
- `docs/ux/capturas-c2/` (88): administracion-1024.webp, administracion-1440.webp, administracion-320.webp, administracion-375.webp, administracion-768.webp, agenda-dia-1024.webp, agenda-dia-1440.webp, agenda-dia-320.webp, agenda-dia-375.webp, agenda-dia-768.webp, agenda-lista-1024.webp, agenda-lista-1440.webp, agenda-lista-320.webp, agenda-lista-375.webp, agenda-lista-768.webp, agenda-mes-1024.webp, agenda-mes-1440.webp, agenda-mes-320.webp, agenda-mes-375.webp, agenda-mes-768.webp, agenda-semana-1024.webp, agenda-semana-1440.webp, agenda-semana-768.webp, documentos-catalogo-1024.webp, documentos-catalogo-1440.webp, documentos-catalogo-320.webp, documentos-catalogo-375.webp, documentos-catalogo-768.webp, documentos-paciente-1024.webp, documentos-paciente-1440.webp, documentos-paciente-320.webp, documentos-paciente-375.webp, documentos-paciente-768.webp, finanzas-1024.webp, finanzas-1440.webp, finanzas-320.webp, finanzas-375.webp, finanzas-768.webp, finanzas-cuenta-1024.webp, finanzas-cuenta-1440.webp, finanzas-cuenta-320.webp, finanzas-cuenta-375.webp, finanzas-cuenta-768.webp, finanzas-reportes-1024.webp, finanzas-reportes-1440.webp, finanzas-reportes-320.webp, finanzas-reportes-375.webp, finanzas-reportes-768.webp, int-detalle-cita-1024.webp, int-detalle-cita-1440.webp, int-detalle-cita-320.webp, int-detalle-cita-375.webp, int-detalle-cita-768.webp, int-menu-mas-320.webp, int-menu-mas-375.webp, int-reprogramar-1024.webp, int-reprogramar-320.webp, int-reprogramar-768.webp, int-resumen-cita-1024.webp, int-resumen-cita-1440.webp, int-resumen-cita-320.webp, int-resumen-cita-375.webp, int-resumen-cita-768.webp, pacientes-1024.webp, pacientes-1440.webp, pacientes-320.webp, pacientes-375.webp, pacientes-768.webp, panel-1024.webp, panel-1440.webp, panel-320.webp, panel-375.webp, panel-768.webp, profesionales-1024.webp, profesionales-1440.webp, profesionales-320.webp, profesionales-375.webp, profesionales-768.webp, servicios-1024.webp, servicios-1440.webp, servicios-320.webp, servicios-375.webp, servicios-768.webp, whatsapp-1024.webp, whatsapp-1440.webp, whatsapp-320.webp, whatsapp-375.webp, whatsapp-768.webp
- `docs/ux/capturas-r0/` (101): administracion-1024.webp, administracion-1440.webp, administracion-320.webp, administracion-375.webp, administracion-768.webp, agenda-dia-1024.webp, agenda-dia-1440.webp, agenda-dia-320.webp, agenda-dia-375.webp, agenda-dia-768.webp, agenda-lista-1024.webp, agenda-lista-1440.webp, agenda-lista-320.webp, agenda-lista-375.webp, agenda-lista-768.webp, agenda-mes-1024.webp, agenda-mes-1440.webp, agenda-mes-320.webp, agenda-mes-375.webp, agenda-mes-768.webp, agenda-semana-1024.webp, agenda-semana-1440.webp, agenda-semana-320.webp, agenda-semana-375.webp, agenda-semana-768.webp, documentos-catalogo-1024.webp, documentos-catalogo-1440.webp, documentos-catalogo-320.webp, documentos-catalogo-375.webp, documentos-catalogo-768.webp, documentos-paciente-1024.webp, documentos-paciente-1440.webp, documentos-paciente-320.webp, documentos-paciente-375.webp, documentos-paciente-768.webp, finanzas-1024.webp, finanzas-1440.webp, finanzas-320.webp, finanzas-375.webp, finanzas-768.webp, finanzas-cuenta-1024.webp, finanzas-cuenta-1440.webp, finanzas-cuenta-320.webp, finanzas-cuenta-375.webp, finanzas-cuenta-768.webp, finanzas-reportes-1024.webp, finanzas-reportes-1440.webp, finanzas-reportes-320.webp, finanzas-reportes-375.webp, finanzas-reportes-768.webp, int-detalle-cita-1024.webp, int-detalle-cita-1440.webp, int-detalle-cita-320.webp, int-detalle-cita-375.webp, int-detalle-cita-768.webp, int-menu-mas-1024.webp, int-menu-mas-1440.webp, int-menu-mas-320.webp, int-menu-mas-375.webp, int-menu-mas-768.webp, int-reprogramar-1024.webp, int-reprogramar-1440.webp, int-reprogramar-320.webp, int-reprogramar-375.webp, int-reprogramar-768.webp, int-resumen-cita-1024.webp, int-resumen-cita-1440.webp, int-resumen-cita-320.webp, int-resumen-cita-375.webp, int-resumen-cita-768.webp, login-1024.webp, login-1440.webp, login-320.webp, login-360.webp, login-375.webp, login-768.webp, pacientes-1024.webp, pacientes-1440.webp, pacientes-320.webp, pacientes-375.webp, pacientes-768.webp, panel-1024.webp, panel-1440.webp, panel-320.webp, panel-375.webp, panel-768.webp, profesionales-1024.webp, profesionales-1440.webp, profesionales-320.webp, profesionales-375.webp, profesionales-768.webp, servicios-1024.webp, servicios-1440.webp, servicios-320.webp, servicios-375.webp, servicios-768.webp, whatsapp-1024.webp, whatsapp-1440.webp, whatsapp-320.webp, whatsapp-375.webp, whatsapp-768.webp
- `docs/ux/capturas-r1/` (147): administracion-1024.webp, administracion-1440.webp, administracion-320.webp, administracion-375.webp, administracion-768.webp, agenda-dia-1024.webp, agenda-dia-1440.webp, agenda-dia-320.webp, agenda-dia-375.webp, agenda-dia-768.webp, agenda-lista-1024.webp, agenda-lista-1440.webp, agenda-lista-320.webp, agenda-lista-375.webp, agenda-lista-768.webp, agenda-mes-1024.webp, agenda-mes-1440.webp, agenda-mes-320.webp, agenda-mes-375.webp, agenda-mes-768.webp, agenda-semana-1024.webp, agenda-semana-1440.webp, agenda-semana-320.webp, agenda-semana-375.webp, agenda-semana-768.webp, aux-int-menu-mas-1440.webp, aux-int-menu-mas-375.webp, documentos-catalogo-1024.webp, documentos-catalogo-1440.webp, documentos-catalogo-320.webp, documentos-catalogo-375.webp, documentos-catalogo-768.webp, documentos-paciente-1024.webp, documentos-paciente-1440.webp, documentos-paciente-320.webp, documentos-paciente-375.webp, documentos-paciente-768.webp, ficha-paciente-1024.webp, ficha-paciente-1440.webp, ficha-paciente-320.webp, ficha-paciente-375.webp, ficha-paciente-768.webp, finanzas-1024.webp, finanzas-1440.webp, finanzas-320.webp, finanzas-375.webp, finanzas-768.webp, finanzas-cuenta-1024.webp, finanzas-cuenta-1440.webp, finanzas-cuenta-320.webp, finanzas-cuenta-375.webp, finanzas-cuenta-768.webp, finanzas-gastos-1024.webp, finanzas-gastos-1440.webp, finanzas-gastos-320.webp, finanzas-gastos-375.webp, finanzas-gastos-768.webp, finanzas-reportes-1024.webp, finanzas-reportes-1440.webp, finanzas-reportes-320.webp, finanzas-reportes-375.webp, finanzas-reportes-768.webp, historia-clinica-1024.webp, historia-clinica-1440.webp, historia-clinica-320.webp, historia-clinica-375.webp, historia-clinica-768.webp, int-destructivo-1024.webp, int-destructivo-1440.webp, int-destructivo-320.webp, int-destructivo-375.webp, int-destructivo-768.webp, int-detalle-cita-1024.webp, int-detalle-cita-1440.webp, int-detalle-cita-320.webp, int-detalle-cita-375.webp, int-detalle-cita-768.webp, int-filtros-pacientes-1024.webp, int-filtros-pacientes-1440.webp, int-filtros-pacientes-320.webp, int-filtros-pacientes-375.webp, int-filtros-pacientes-768.webp, int-filtros-reportes-1024.webp, int-filtros-reportes-1440.webp, int-filtros-reportes-320.webp, int-filtros-reportes-375.webp, int-filtros-reportes-768.webp, int-mas-finanzas-1024.webp, int-mas-finanzas-1440.webp, int-mas-finanzas-320.webp, int-mas-finanzas-375.webp, int-mas-finanzas-768.webp, int-menu-mas-1024.webp, int-menu-mas-1440.webp, int-menu-mas-320.webp, int-menu-mas-375.webp, int-menu-mas-768.webp, int-reprogramar-1024.webp, int-reprogramar-1440.webp, int-reprogramar-320.webp, int-reprogramar-375.webp, int-reprogramar-768.webp, int-resumen-cita-1024.webp, int-resumen-cita-1440.webp, int-resumen-cita-320.webp, int-resumen-cita-375.webp, int-resumen-cita-768.webp, int-vacio-catalogo-1024.webp, int-vacio-catalogo-1440.webp, int-vacio-catalogo-320.webp, int-vacio-catalogo-375.webp, int-vacio-catalogo-768.webp, login-1024.webp, login-1440.webp, login-320.webp, login-375.webp, login-768.webp, pacientes-1024.webp, pacientes-1440.webp, pacientes-320.webp, pacientes-375.webp, pacientes-768.webp, panel-1024.webp, panel-1440.webp, panel-320.webp, panel-375.webp, panel-768.webp, profesionales-1024.webp, profesionales-1440.webp, profesionales-320.webp, profesionales-375.webp, profesionales-768.webp, servicios-1024.webp, servicios-1440.webp, servicios-320.webp, servicios-375.webp, servicios-768.webp, vacio-laboratorios-1024.webp, vacio-laboratorios-1440.webp, vacio-laboratorios-320.webp, vacio-laboratorios-375.webp, vacio-laboratorios-768.webp, whatsapp-1024.webp, whatsapp-1440.webp, whatsapp-320.webp, whatsapp-375.webp, whatsapp-768.webp
- `docs/ux/capturas-r2/` (47): panel-1024.webp, panel-1440.webp, panel-320.webp, panel-375.webp, panel-768.webp, panel-auxiliar-1024.webp, panel-auxiliar-1440.webp, panel-auxiliar-320.webp, panel-auxiliar-375.webp, panel-auxiliar-768.webp, panel-completo-1024.webp, panel-completo-1440.webp, panel-completo-320.webp, panel-completo-375.webp, panel-completo-768.webp, panel-desplegado-1024.webp, panel-desplegado-1440.webp, panel-desplegado-320.webp, panel-desplegado-375.webp, panel-desplegado-768.webp, panel-error-1024.webp, panel-error-1440.webp, panel-error-320.webp, panel-error-375.webp, panel-error-768.webp, panel-muchos-1024.webp, panel-muchos-1440.webp, panel-muchos-320.webp, panel-muchos-375.webp, panel-muchos-768.webp, panel-respuestas-abiertas-1024.webp, panel-respuestas-abiertas-1440.webp, panel-respuestas-abiertas-320.webp, panel-respuestas-abiertas-375.webp, panel-respuestas-abiertas-768.webp, panel-sin-citas-permiso-1024.webp, panel-sin-citas-permiso-1440.webp, panel-sin-citas-permiso-320.webp, panel-sin-citas-permiso-375.webp, panel-sin-citas-permiso-768.webp, panel-vacio-1024.webp, panel-vacio-1440.webp, panel-vacio-320.webp, panel-vacio-375.webp, panel-vacio-768.webp, panel-volver-1440.webp, panel-volver-375.webp
- `docs/ux/capturas-r3/` (90): agenda-auxiliar-1440.webp, agenda-auxiliar-375.webp, agenda-auxiliar-768.webp, agenda-dia-1024.webp, agenda-dia-1440.webp, agenda-dia-320.webp, agenda-dia-375.webp, agenda-dia-768.webp, agenda-dia-muchos-1024.webp, agenda-dia-muchos-1440.webp, agenda-dia-muchos-320.webp, agenda-dia-muchos-375.webp, agenda-dia-muchos-768.webp, agenda-dia-vacio-1024.webp, agenda-dia-vacio-1440.webp, agenda-dia-vacio-320.webp, agenda-dia-vacio-375.webp, agenda-dia-vacio-768.webp, agenda-error-1024.webp, agenda-error-1440.webp, agenda-error-375.webp, agenda-error-768.webp, agenda-filtros-abiertos-1024.webp, agenda-filtros-abiertos-1440.webp, agenda-filtros-abiertos-320.webp, agenda-filtros-abiertos-375.webp, agenda-filtros-abiertos-768.webp, agenda-lista-1024.webp, agenda-lista-1440.webp, agenda-lista-320.webp, agenda-lista-375.webp, agenda-lista-768.webp, agenda-lista-combinado-1024.webp, agenda-lista-combinado-1440.webp, agenda-lista-combinado-320.webp, agenda-lista-combinado-375.webp, agenda-lista-combinado-768.webp, agenda-lista-completa-1440.webp, agenda-lista-completa-375.webp, agenda-lista-vacia-1440.webp, agenda-lista-vacia-375.webp, agenda-mes-1024.webp, agenda-mes-1440.webp, agenda-mes-320.webp, agenda-mes-375.webp, agenda-mes-768.webp, agenda-mes-completo-1440.webp, agenda-mes-completo-375.webp, agenda-resumen-1024.webp, agenda-resumen-1440.webp, agenda-resumen-320.webp, agenda-resumen-375.webp, agenda-resumen-768.webp, agenda-semana-1024.webp, agenda-semana-1440.webp, agenda-semana-320.webp, agenda-semana-375.webp, agenda-semana-768.webp, agenda-semana-canceladas-1024.webp, agenda-semana-canceladas-1440.webp, agenda-semana-canceladas-375.webp, agenda-semana-canceladas-768.webp, agenda-solo-lectura-1440.webp, agenda-solo-lectura-375.webp, agenda-solo-lectura-768.webp, cita-desde-agenda-1024.webp, cita-desde-agenda-1440.webp, cita-desde-agenda-320.webp, cita-desde-agenda-375.webp, cita-desde-agenda-768.webp, cita-desde-panel-1024.webp, cita-desde-panel-1440.webp, cita-desde-panel-320.webp, cita-desde-panel-375.webp, cita-desde-panel-768.webp, reg-form-1440.webp, reg-form-375.webp, reg-form-768.webp, reg-pacientes-1440.webp, reg-pacientes-375.webp, reg-pacientes-768.webp, reg-panel-1440.webp, reg-panel-375.webp, reg-panel-768.webp, volver-1440.webp, volver-375.webp, volver-768.webp, volver2-1440.webp, volver2-375.webp, volver2-768.webp
- `docs/ux/capturas-r4-1/` (67): busqueda-1024.webp, busqueda-1440.webp, busqueda-320.webp, busqueda-375.webp, busqueda-768.webp, cargando-1024.webp, cargando-1440.webp, cargando-320.webp, cargando-375.webp, cargando-768.webp, error-1024.webp, error-1440.webp, error-320.webp, error-375.webp, error-768.webp, filtro-inactivos-1024.webp, filtro-inactivos-1440.webp, filtro-inactivos-320.webp, filtro-inactivos-375.webp, filtro-inactivos-768.webp, filtro-y-busqueda-1024.webp, filtro-y-busqueda-1440.webp, filtro-y-busqueda-320.webp, filtro-y-busqueda-375.webp, filtro-y-busqueda-768.webp, filtros-abiertos-320.webp, filtros-abiertos-375.webp, lista-completa-1024.webp, lista-completa-1440.webp, lista-completa-320.webp, lista-completa-375.webp, lista-completa-768.webp, lista-inicial-1024.webp, lista-inicial-1440.webp, lista-inicial-320.webp, lista-inicial-375.webp, lista-inicial-768.webp, pagina-2-1024.webp, pagina-2-1440.webp, pagina-2-320.webp, pagina-2-375.webp, pagina-2-768.webp, rol-admin-1024.webp, rol-admin-1440.webp, rol-admin-320.webp, rol-admin-375.webp, rol-admin-768.webp, rol-auxiliar-1024.webp, rol-auxiliar-1440.webp, rol-auxiliar-320.webp, rol-auxiliar-375.webp, rol-auxiliar-768.webp, rol-odontologo-1024.webp, rol-odontologo-1440.webp, rol-odontologo-320.webp, rol-odontologo-375.webp, rol-odontologo-768.webp, sin-coincidencias-1024.webp, sin-coincidencias-1440.webp, sin-coincidencias-320.webp, sin-coincidencias-375.webp, sin-coincidencias-768.webp, sin-pacientes-1024.webp, sin-pacientes-1440.webp, sin-pacientes-320.webp, sin-pacientes-375.webp, sin-pacientes-768.webp
- `docs/ux/capturas-r4-2/` (105): duplicado-1024.webp, duplicado-1440.webp, duplicado-320.webp, duplicado-375.webp, duplicado-768.webp, duplicado-completa-1024.webp, duplicado-completa-1440.webp, duplicado-completa-320.webp, duplicado-completa-375.webp, duplicado-completa-768.webp, duplicado-sin-justificar-1024.webp, duplicado-sin-justificar-1440.webp, duplicado-sin-justificar-320.webp, duplicado-sin-justificar-375.webp, duplicado-sin-justificar-768.webp, editar-1024.webp, editar-1440.webp, editar-320.webp, editar-375.webp, editar-768.webp, editar-completa-1024.webp, editar-completa-1440.webp, editar-completa-320.webp, editar-completa-375.webp, editar-completa-768.webp, editar-documento-repetido-1024.webp, editar-documento-repetido-1440.webp, editar-documento-repetido-320.webp, editar-documento-repetido-375.webp, editar-documento-repetido-768.webp, editar-errores-1024.webp, editar-errores-1440.webp, editar-errores-320.webp, editar-errores-375.webp, editar-errores-768.webp, editar-errores-completa-1024.webp, editar-errores-completa-1440.webp, editar-errores-completa-320.webp, editar-errores-completa-375.webp, editar-errores-completa-768.webp, nuevo-1024.webp, nuevo-1440.webp, nuevo-320.webp, nuevo-375.webp, nuevo-768.webp, nuevo-completa-1024.webp, nuevo-completa-1440.webp, nuevo-completa-320.webp, nuevo-completa-375.webp, nuevo-completa-768.webp, nuevo-errores-1024.webp, nuevo-errores-1440.webp, nuevo-errores-320.webp, nuevo-errores-375.webp, nuevo-errores-768.webp, nuevo-errores-completa-1024.webp, nuevo-errores-completa-1440.webp, nuevo-errores-completa-320.webp, nuevo-errores-completa-375.webp, nuevo-errores-completa-768.webp, nuevo-formato-1024.webp, nuevo-formato-1440.webp, nuevo-formato-320.webp, nuevo-formato-375.webp, nuevo-formato-768.webp, nuevo-formato-completa-1024.webp, nuevo-formato-completa-1440.webp, nuevo-formato-completa-320.webp, nuevo-formato-completa-375.webp, nuevo-formato-completa-768.webp, nuevo-rechazo-servidor-1024.webp, nuevo-rechazo-servidor-1440.webp, nuevo-rechazo-servidor-320.webp, nuevo-rechazo-servidor-375.webp, nuevo-rechazo-servidor-768.webp, nuevo-sin-servicio-1024.webp, nuevo-sin-servicio-1440.webp, nuevo-sin-servicio-320.webp, nuevo-sin-servicio-375.webp, nuevo-sin-servicio-768.webp, rol-admin-editar-1024.webp, rol-admin-editar-1440.webp, rol-admin-editar-320.webp, rol-admin-editar-375.webp, rol-admin-editar-768.webp, rol-auxiliar-editar-1024.webp, rol-auxiliar-editar-1440.webp, rol-auxiliar-editar-320.webp, rol-auxiliar-editar-375.webp, rol-auxiliar-editar-768.webp, rol-odontologo-editar-1024.webp, rol-odontologo-editar-1440.webp, rol-odontologo-editar-320.webp, rol-odontologo-editar-375.webp, rol-odontologo-editar-768.webp, salir-editar-1024.webp, salir-editar-1440.webp, salir-editar-320.webp, salir-editar-375.webp, salir-editar-768.webp, salir-nuevo-1024.webp, salir-nuevo-1440.webp, salir-nuevo-320.webp, salir-nuevo-375.webp, salir-nuevo-768.webp
- `docs/ux/capturas-r4-3/` (145): administracion-1024.webp, administracion-1440.webp, administracion-320.webp, administracion-375.webp, administracion-768.webp, cargando-1024.webp, cargando-1440.webp, cargando-320.webp, cargando-375.webp, cargando-768.webp, citas-en-curso-1024.webp, citas-en-curso-1440.webp, citas-en-curso-320.webp, citas-en-curso-375.webp, citas-en-curso-768.webp, citas-error-1024.webp, citas-error-1440.webp, citas-error-320.webp, citas-error-375.webp, citas-error-768.webp, citas-todas-1024.webp, citas-todas-1440.webp, citas-todas-320.webp, citas-todas-375.webp, citas-todas-768.webp, citas-vacio-1024.webp, citas-vacio-1440.webp, citas-vacio-320.webp, citas-vacio-375.webp, citas-vacio-768.webp, con-representante-completa-1024.webp, con-representante-completa-1440.webp, con-representante-completa-320.webp, con-representante-completa-375.webp, con-representante-completa-768.webp, creado-1024.webp, creado-1440.webp, creado-320.webp, creado-375.webp, creado-768.webp, datos-incompletos-completa-1024.webp, datos-incompletos-completa-1440.webp, datos-incompletos-completa-320.webp, datos-incompletos-completa-375.webp, datos-incompletos-completa-768.webp, editado-1024.webp, editado-1440.webp, editado-320.webp, editado-375.webp, editado-768.webp, error-1024.webp, error-1440.webp, error-320.webp, error-375.webp, error-768.webp, ficha-1024.webp, ficha-1440.webp, ficha-320.webp, ficha-375.webp, ficha-768.webp, ficha-completa-1024.webp, ficha-completa-1440.webp, ficha-completa-320.webp, ficha-completa-375.webp, ficha-completa-768.webp, ficha-una-cita-1024.webp, ficha-una-cita-1440.webp, ficha-una-cita-320.webp, ficha-una-cita-375.webp, ficha-una-cita-768.webp, guardado-fallido-1024.webp, guardado-fallido-1440.webp, guardado-fallido-320.webp, guardado-fallido-375.webp, guardado-fallido-768.webp, inactivo-1024.webp, inactivo-1440.webp, inactivo-320.webp, inactivo-375.webp, inactivo-768.webp, inactivo-completa-1024.webp, inactivo-completa-1440.webp, inactivo-completa-320.webp, inactivo-completa-375.webp, inactivo-completa-768.webp, menor-sin-representante-1024.webp, menor-sin-representante-1440.webp, menor-sin-representante-320.webp, menor-sin-representante-375.webp, menor-sin-representante-768.webp, nombre-largo-1024.webp, nombre-largo-1440.webp, nombre-largo-320.webp, nombre-largo-375.webp, nombre-largo-768.webp, privacidad-1024.webp, privacidad-1440.webp, privacidad-320.webp, privacidad-375.webp, privacidad-768.webp, privacidad-error-completa-1024.webp, privacidad-error-completa-1440.webp, privacidad-error-completa-320.webp, privacidad-error-completa-375.webp, privacidad-error-completa-768.webp, privacidad-historial-completa-1024.webp, privacidad-historial-completa-1440.webp, privacidad-historial-completa-320.webp, privacidad-historial-completa-375.webp, privacidad-historial-completa-768.webp, rol-admin-1024.webp, rol-admin-1440.webp, rol-admin-320.webp, rol-admin-375.webp, rol-admin-768.webp, rol-auxiliar-1024.webp, rol-auxiliar-1440.webp, rol-auxiliar-320.webp, rol-auxiliar-375.webp, rol-auxiliar-768.webp, rol-odontologo-1024.webp, rol-odontologo-1440.webp, rol-odontologo-320.webp, rol-odontologo-375.webp, rol-odontologo-768.webp, ventana-consentimiento-1024.webp, ventana-consentimiento-1440.webp, ventana-consentimiento-320.webp, ventana-consentimiento-375.webp, ventana-consentimiento-768.webp, ventana-desactivar-1024.webp, ventana-desactivar-1440.webp, ventana-desactivar-320.webp, ventana-desactivar-375.webp, ventana-desactivar-768.webp, ventana-preferencia-1024.webp, ventana-preferencia-1440.webp, ventana-preferencia-320.webp, ventana-preferencia-375.webp, ventana-preferencia-768.webp, ventana-representante-1024.webp, ventana-representante-1440.webp, ventana-representante-320.webp, ventana-representante-375.webp, ventana-representante-768.webp
- `docs/ux/capturas-r4/` (179): editar-1024.webp, editar-1440.webp, editar-320.webp, editar-375.webp, editar-768.webp, editar-completa-1024.webp, editar-completa-1440.webp, editar-completa-320.webp, editar-completa-375.webp, editar-completa-768.webp, ficha-1024.webp, ficha-1440.webp, ficha-320.webp, ficha-375.webp, ficha-768.webp, ficha-completa-1024.webp, ficha-completa-1440.webp, ficha-completa-320.webp, ficha-completa-375.webp, ficha-completa-768.webp, ficha-desactivar-1024.webp, ficha-desactivar-1440.webp, ficha-desactivar-320.webp, ficha-desactivar-375.webp, ficha-desactivar-768.webp, ficha-error-1024.webp, ficha-error-1440.webp, ficha-error-320.webp, ficha-error-375.webp, ficha-error-768.webp, ficha-form-consentimiento-1024.webp, ficha-form-consentimiento-1440.webp, ficha-form-consentimiento-320.webp, ficha-form-consentimiento-375.webp, ficha-form-consentimiento-768.webp, ficha-form-preferencia-1024.webp, ficha-form-preferencia-1440.webp, ficha-form-preferencia-320.webp, ficha-form-preferencia-375.webp, ficha-form-preferencia-768.webp, ficha-form-representante-1024.webp, ficha-form-representante-1440.webp, ficha-form-representante-320.webp, ficha-form-representante-375.webp, ficha-form-representante-768.webp, ficha-inactivo-1024.webp, ficha-inactivo-1440.webp, ficha-inactivo-320.webp, ficha-inactivo-375.webp, ficha-inactivo-768.webp, ficha-menor-1024.webp, ficha-menor-1440.webp, ficha-menor-320.webp, ficha-menor-375.webp, ficha-menor-768.webp, ficha-nombre-largo-1024.webp, ficha-nombre-largo-1440.webp, ficha-nombre-largo-320.webp, ficha-nombre-largo-375.webp, ficha-nombre-largo-768.webp, ficha-representante-completa-1024.webp, ficha-representante-completa-1440.webp, ficha-representante-completa-320.webp, ficha-representante-completa-375.webp, ficha-representante-completa-768.webp, lista-1024.webp, lista-1440.webp, lista-320.webp, lista-375.webp, lista-768.webp, lista-busqueda-1024.webp, lista-busqueda-1440.webp, lista-busqueda-320.webp, lista-busqueda-375.webp, lista-busqueda-768.webp, lista-cargando-1024.webp, lista-cargando-1440.webp, lista-cargando-320.webp, lista-cargando-375.webp, lista-cargando-768.webp, lista-completa-1024.webp, lista-completa-1440.webp, lista-completa-320.webp, lista-completa-375.webp, lista-completa-768.webp, lista-error-1024.webp, lista-error-1440.webp, lista-error-320.webp, lista-error-375.webp, lista-error-768.webp, lista-inactivos-1024.webp, lista-inactivos-1440.webp, lista-inactivos-320.webp, lista-inactivos-375.webp, lista-inactivos-768.webp, lista-inicial-1024.webp, lista-inicial-1440.webp, lista-inicial-320.webp, lista-inicial-375.webp, lista-inicial-768.webp, lista-sin-resultados-1024.webp, lista-sin-resultados-1440.webp, lista-sin-resultados-320.webp, lista-sin-resultados-375.webp, lista-sin-resultados-768.webp, lista-todos-1024.webp, lista-todos-1440.webp, lista-todos-320.webp, lista-todos-375.webp, lista-todos-768.webp, nuevo-1024.webp, nuevo-1440.webp, nuevo-320.webp, nuevo-375.webp, nuevo-768.webp, nuevo-completa-1024.webp, nuevo-completa-1440.webp, nuevo-completa-320.webp, nuevo-completa-375.webp, nuevo-completa-768.webp, nuevo-duplicado-completa-1024.webp, nuevo-duplicado-completa-1440.webp, nuevo-duplicado-completa-320.webp, nuevo-duplicado-completa-375.webp, nuevo-duplicado-completa-768.webp, nuevo-error-servidor-1024.webp, nuevo-error-servidor-1440.webp, nuevo-error-servidor-320.webp, nuevo-error-servidor-375.webp, nuevo-error-servidor-768.webp, nuevo-errores-1024.webp, nuevo-errores-1440.webp, nuevo-errores-320.webp, nuevo-errores-375.webp, nuevo-errores-768.webp, nuevo-errores-completa-1024.webp, nuevo-errores-completa-1440.webp, nuevo-errores-completa-320.webp, nuevo-errores-completa-375.webp, nuevo-errores-completa-768.webp, propuesta-ficha-1440.webp, propuesta-ficha-375.webp, propuesta-ficha-768.webp, propuesta-formulario-1440.webp, propuesta-formulario-375.webp, propuesta-formulario-768.webp, propuesta-lista-1440.webp, propuesta-lista-375.webp, propuesta-lista-768.webp, rol-admin-ficha-completa-1024.webp, rol-admin-ficha-completa-1440.webp, rol-admin-ficha-completa-320.webp, rol-admin-ficha-completa-375.webp, rol-admin-ficha-completa-768.webp, rol-admin-lista-1024.webp, rol-admin-lista-1440.webp, rol-admin-lista-320.webp, rol-admin-lista-375.webp, rol-admin-lista-768.webp, rol-auxiliar-ficha-completa-1024.webp, rol-auxiliar-ficha-completa-1440.webp, rol-auxiliar-ficha-completa-320.webp, rol-auxiliar-ficha-completa-375.webp, rol-auxiliar-ficha-completa-768.webp, rol-auxiliar-lista-1024.webp, rol-auxiliar-lista-1440.webp, rol-auxiliar-lista-320.webp, rol-auxiliar-lista-375.webp, rol-auxiliar-lista-768.webp, rol-odontologo-ficha-completa-1024.webp, rol-odontologo-ficha-completa-1440.webp, rol-odontologo-ficha-completa-320.webp, rol-odontologo-ficha-completa-375.webp, rol-odontologo-ficha-completa-768.webp, rol-odontologo-lista-1024.webp, rol-odontologo-lista-1440.webp, rol-odontologo-lista-320.webp, rol-odontologo-lista-375.webp, rol-odontologo-lista-768.webp
- `docs/ux/capturas-r5-1/` (105): borrador-aviso-1024.webp, borrador-aviso-1440.webp, borrador-aviso-320.webp, borrador-aviso-375.webp, borrador-aviso-768.webp, borrador-error-1024.webp, borrador-error-1440.webp, borrador-error-320.webp, borrador-error-375.webp, borrador-error-768.webp, borrador-guardado-1024.webp, borrador-guardado-1440.webp, borrador-guardado-320.webp, borrador-guardado-375.webp, borrador-guardado-768.webp, borrador-guardando-1024.webp, borrador-guardando-1440.webp, borrador-guardando-320.webp, borrador-guardando-375.webp, borrador-guardando-768.webp, borrador-modificado-1024.webp, borrador-modificado-1440.webp, borrador-modificado-320.webp, borrador-modificado-375.webp, borrador-modificado-768.webp, nota-aviso-1024.webp, nota-aviso-1440.webp, nota-aviso-320.webp, nota-aviso-375.webp, nota-aviso-768.webp, nota-aviso-procedimiento-1024.webp, nota-aviso-procedimiento-1440.webp, nota-aviso-procedimiento-320.webp, nota-aviso-procedimiento-375.webp, nota-aviso-procedimiento-768.webp, nota-aviso-seccion-1024.webp, nota-aviso-seccion-1440.webp, nota-aviso-seccion-320.webp, nota-aviso-seccion-375.webp, nota-aviso-seccion-768.webp, nota-error-1024.webp, nota-error-1440.webp, nota-error-320.webp, nota-error-375.webp, nota-error-768.webp, nota-guardada-1024.webp, nota-guardada-1440.webp, nota-guardada-320.webp, nota-guardada-375.webp, nota-guardada-768.webp, nota-guardando-1024.webp, nota-guardando-1440.webp, nota-guardando-320.webp, nota-guardando-375.webp, nota-guardando-768.webp, nota-modificada-1024.webp, nota-modificada-1440.webp, nota-modificada-320.webp, nota-modificada-375.webp, nota-modificada-768.webp, notas-bloqueadas-1024.webp, notas-bloqueadas-1440.webp, notas-bloqueadas-320.webp, notas-bloqueadas-375.webp, notas-bloqueadas-768.webp, pdf-bloqueado-1024.webp, pdf-bloqueado-1440.webp, pdf-bloqueado-320.webp, pdf-bloqueado-375.webp, pdf-bloqueado-768.webp, pdf-otra-pestana-antes-1024.webp, pdf-otra-pestana-antes-1440.webp, pdf-otra-pestana-antes-320.webp, pdf-otra-pestana-antes-375.webp, pdf-otra-pestana-antes-768.webp, pdf-otra-pestana-bloqueado-1024.webp, pdf-otra-pestana-bloqueado-1440.webp, pdf-otra-pestana-bloqueado-320.webp, pdf-otra-pestana-bloqueado-375.webp, pdf-otra-pestana-bloqueado-768.webp, pdf-revision-1024.webp, pdf-revision-1440.webp, pdf-revision-320.webp, pdf-revision-375.webp, pdf-revision-768.webp, pdf-revision-ampliado-1024.webp, pdf-revision-ampliado-1440.webp, pdf-revision-ampliado-320.webp, pdf-revision-ampliado-375.webp, pdf-revision-ampliado-768.webp, pdf-sin-soporte-1024.webp, pdf-sin-soporte-1440.webp, pdf-sin-soporte-320.webp, pdf-sin-soporte-375.webp, pdf-sin-soporte-768.webp, pdf-visor-1024.webp, pdf-visor-1440.webp, pdf-visor-320.webp, pdf-visor-375.webp, pdf-visor-768.webp, pdf-visor-borrador-1024.webp, pdf-visor-borrador-1440.webp, pdf-visor-borrador-320.webp, pdf-visor-borrador-375.webp, pdf-visor-borrador-768.webp
- `docs/ux/capturas-r5-2/` (225): descarga-en-curso-1024.webp, descarga-en-curso-1440.webp, descarga-en-curso-320.webp, descarga-en-curso-375.webp, descarga-en-curso-768.webp, descarga-error-1024.webp, descarga-error-1440.webp, descarga-error-320.webp, descarga-error-375.webp, descarga-error-768.webp, descarga-lista-1024.webp, descarga-lista-1440.webp, descarga-lista-320.webp, descarga-lista-375.webp, descarga-lista-768.webp, detalle-anulado-1024.webp, detalle-anulado-1440.webp, detalle-anulado-320.webp, detalle-anulado-375.webp, detalle-anulado-768.webp, detalle-borrador-1024.webp, detalle-borrador-1440.webp, detalle-borrador-320.webp, detalle-borrador-375.webp, detalle-borrador-768.webp, detalle-expirado-1024.webp, detalle-expirado-1440.webp, detalle-expirado-320.webp, detalle-expirado-375.webp, detalle-expirado-768.webp, detalle-firmado-1024.webp, detalle-firmado-1440.webp, detalle-firmado-320.webp, detalle-firmado-375.webp, detalle-firmado-768.webp, detalle-firmado-inicio-1024.webp, detalle-firmado-inicio-1440.webp, detalle-firmado-inicio-320.webp, detalle-firmado-inicio-375.webp, detalle-firmado-inicio-768.webp, detalle-no-disponible-1024.webp, detalle-no-disponible-1440.webp, detalle-no-disponible-320.webp, detalle-no-disponible-375.webp, detalle-no-disponible-768.webp, detalle-parcial-1024.webp, detalle-parcial-1440.webp, detalle-parcial-320.webp, detalle-parcial-375.webp, detalle-parcial-768.webp, detalle-por-revisar-1024.webp, detalle-por-revisar-1440.webp, detalle-por-revisar-320.webp, detalle-por-revisar-375.webp, detalle-por-revisar-768.webp, detalle-rechazado-1024.webp, detalle-rechazado-1440.webp, detalle-rechazado-320.webp, detalle-rechazado-375.webp, detalle-rechazado-768.webp, detalle-respaldo-1024.webp, detalle-respaldo-1440.webp, detalle-respaldo-320.webp, detalle-respaldo-375.webp, detalle-respaldo-768.webp, detalle-sin-autorizacion-1024.webp, detalle-sin-autorizacion-1440.webp, detalle-sin-autorizacion-320.webp, detalle-sin-autorizacion-375.webp, detalle-sin-autorizacion-768.webp, guardado-1024.webp, guardado-1440.webp, guardado-320.webp, guardado-375.webp, guardado-768.webp, guardado-error-1024.webp, guardado-error-1440.webp, guardado-error-320.webp, guardado-error-375.webp, guardado-error-768.webp, lista-1024.webp, lista-1440.webp, lista-320.webp, lista-375.webp, lista-768.webp, lista-administrador-1024.webp, lista-administrador-1440.webp, lista-administrador-320.webp, lista-administrador-375.webp, lista-administrador-768.webp, lista-busqueda-1024.webp, lista-busqueda-1440.webp, lista-busqueda-320.webp, lista-busqueda-375.webp, lista-busqueda-768.webp, lista-cargando-1024.webp, lista-cargando-1440.webp, lista-cargando-320.webp, lista-cargando-375.webp, lista-cargando-768.webp, lista-error-1024.webp, lista-error-1440.webp, lista-error-320.webp, lista-error-375.webp, lista-error-768.webp, lista-filtrada-1024.webp, lista-filtrada-1440.webp, lista-filtrada-320.webp, lista-filtrada-375.webp, lista-filtrada-768.webp, lista-filtros-1024.webp, lista-filtros-1440.webp, lista-filtros-320.webp, lista-filtros-375.webp, lista-filtros-768.webp, lista-inicio-1024.webp, lista-inicio-1440.webp, lista-inicio-320.webp, lista-inicio-375.webp, lista-inicio-768.webp, lista-sin-coincidencias-1024.webp, lista-sin-coincidencias-1440.webp, lista-sin-coincidencias-320.webp, lista-sin-coincidencias-375.webp, lista-sin-coincidencias-768.webp, lista-sin-paciente-1024.webp, lista-sin-paciente-1440.webp, lista-sin-paciente-320.webp, lista-sin-paciente-375.webp, lista-sin-paciente-768.webp, lista-vacia-1024.webp, lista-vacia-1440.webp, lista-vacia-320.webp, lista-vacia-375.webp, lista-vacia-768.webp, nuevo-1024.webp, nuevo-1440.webp, nuevo-320.webp, nuevo-375.webp, nuevo-768.webp, nuevo-creado-1024.webp, nuevo-creado-1440.webp, nuevo-creado-320.webp, nuevo-creado-375.webp, nuevo-creado-768.webp, nuevo-error-1024.webp, nuevo-error-1440.webp, nuevo-error-320.webp, nuevo-error-375.webp, nuevo-error-768.webp, pdf-abriendo-1024.webp, pdf-abriendo-1440.webp, pdf-abriendo-320.webp, pdf-abriendo-375.webp, pdf-abriendo-768.webp, pdf-bloqueado-1024.webp, pdf-bloqueado-1440.webp, pdf-bloqueado-320.webp, pdf-bloqueado-375.webp, pdf-bloqueado-768.webp, pdf-error-1024.webp, pdf-error-1440.webp, pdf-error-320.webp, pdf-error-375.webp, pdf-error-768.webp, pdf-sin-soporte-1024.webp, pdf-sin-soporte-1440.webp, pdf-sin-soporte-320.webp, pdf-sin-soporte-375.webp, pdf-sin-soporte-768.webp, pdf-visor-1024.webp, pdf-visor-1440.webp, pdf-visor-320.webp, pdf-visor-375.webp, pdf-visor-768.webp, plantilla-1024.webp, plantilla-1440.webp, plantilla-320.webp, plantilla-375.webp, plantilla-768.webp, plantilla-aviso-1024.webp, plantilla-aviso-1440.webp, plantilla-aviso-320.webp, plantilla-aviso-375.webp, plantilla-aviso-768.webp, plantillas-1024.webp, plantillas-1440.webp, plantillas-320.webp, plantillas-375.webp, plantillas-768.webp, plantillas-error-1024.webp, plantillas-error-1440.webp, plantillas-error-320.webp, plantillas-error-375.webp, plantillas-error-768.webp, plantillas-sin-coincidencias-1024.webp, plantillas-sin-coincidencias-1440.webp, plantillas-sin-coincidencias-320.webp, plantillas-sin-coincidencias-375.webp, plantillas-sin-coincidencias-768.webp, plantillas-vacio-1024.webp, plantillas-vacio-1440.webp, plantillas-vacio-320.webp, plantillas-vacio-375.webp, plantillas-vacio-768.webp, reglas-1024.webp, reglas-1440.webp, reglas-320.webp, reglas-375.webp, reglas-768.webp, version-1024.webp, version-1440.webp, version-320.webp, version-375.webp, version-768.webp, version-aviso-1024.webp, version-aviso-1440.webp, version-aviso-320.webp, version-aviso-375.webp, version-aviso-768.webp, version-error-1024.webp, version-error-1440.webp, version-error-320.webp, version-error-375.webp, version-error-768.webp
- `docs/ux/capturas-r5-3-diagnostico/` (56): actual-anamnesis-1024.webp, actual-anamnesis-1440.webp, actual-anamnesis-320.webp, actual-anamnesis-375.webp, actual-anamnesis-768.webp, actual-atenciones-1024.webp, actual-atenciones-1440.webp, actual-atenciones-320.webp, actual-atenciones-375.webp, actual-atenciones-768.webp, actual-error-1024.webp, actual-error-1440.webp, actual-error-320.webp, actual-error-375.webp, actual-error-768.webp, actual-linea-1024.webp, actual-linea-1440.webp, actual-linea-320.webp, actual-linea-375.webp, actual-linea-768.webp, actual-muchas-alertas-1024.webp, actual-muchas-alertas-1440.webp, actual-muchas-alertas-320.webp, actual-muchas-alertas-375.webp, actual-muchas-alertas-768.webp, actual-paciente-anterior-1440.webp, actual-resumen-1024.webp, actual-resumen-1440.webp, actual-resumen-320.webp, actual-resumen-375.webp, actual-resumen-768.webp, actual-sin-abrir-1024.webp, actual-sin-abrir-1440.webp, actual-sin-abrir-320.webp, actual-sin-abrir-375.webp, actual-sin-abrir-768.webp, actual-sin-alertas-1024.webp, actual-sin-alertas-1440.webp, actual-sin-alertas-320.webp, actual-sin-alertas-375.webp, actual-sin-alertas-768.webp, propuesta-alertas-1024.webp, propuesta-alertas-1440.webp, propuesta-alertas-320.webp, propuesta-alertas-375.webp, propuesta-alertas-768.webp, propuesta-linea-1024.webp, propuesta-linea-1440.webp, propuesta-linea-320.webp, propuesta-linea-375.webp, propuesta-linea-768.webp, propuesta-resumen-1024.webp, propuesta-resumen-1440.webp, propuesta-resumen-320.webp, propuesta-resumen-375.webp, propuesta-resumen-768.webp
- `docs/ux/capturas-r5-3/` (85): alertas-desactualizadas-1440.webp, alertas-desactualizadas-375.webp, alertas-varias-1024.webp, alertas-varias-1440.webp, alertas-varias-320.webp, alertas-varias-375.webp, alertas-varias-768.webp, atencion-ajena-1024.webp, atencion-ajena-1440.webp, atencion-ajena-320.webp, atencion-ajena-375.webp, atencion-ajena-768.webp, cambio-1-ana-1440.webp, cambio-1-ana-375.webp, cambio-2-carlos-1440.webp, cambio-2-carlos-375.webp, cambio-3-atras-1440.webp, cambio-3-atras-375.webp, cambio-4-adelante-1440.webp, cambio-4-adelante-375.webp, cargando-1024.webp, cargando-1440.webp, cargando-320.webp, cargando-375.webp, cargando-768.webp, error-1024.webp, error-1440.webp, error-320.webp, error-375.webp, error-768.webp, error-atenciones-1024.webp, error-atenciones-1440.webp, error-atenciones-320.webp, error-atenciones-375.webp, error-atenciones-768.webp, linea-1024.webp, linea-1440.webp, linea-320.webp, linea-375.webp, linea-768.webp, linea-filtrada-1024.webp, linea-filtrada-1440.webp, linea-filtrada-320.webp, linea-filtrada-375.webp, linea-filtrada-768.webp, otro-paciente-1024.webp, otro-paciente-1440.webp, otro-paciente-320.webp, otro-paciente-375.webp, otro-paciente-768.webp, registro-abierto-1024.webp, registro-abierto-1440.webp, registro-abierto-320.webp, registro-abierto-375.webp, registro-abierto-768.webp, resumen-1024.webp, resumen-1440.webp, resumen-320.webp, resumen-375.webp, resumen-768.webp, resumen-cerrada-1024.webp, resumen-cerrada-1440.webp, resumen-cerrada-320.webp, resumen-cerrada-375.webp, resumen-cerrada-768.webp, seccion-anamnesis-1024.webp, seccion-anamnesis-1440.webp, seccion-anamnesis-320.webp, seccion-anamnesis-375.webp, seccion-anamnesis-768.webp, seccion-documentos-1024.webp, seccion-documentos-1440.webp, seccion-documentos-320.webp, seccion-documentos-375.webp, seccion-documentos-768.webp, vacio-1024.webp, vacio-1440.webp, vacio-320.webp, vacio-375.webp, vacio-768.webp, vacio-linea-1024.webp, vacio-linea-1440.webp, vacio-linea-320.webp, vacio-linea-375.webp, vacio-linea-768.webp
- `docs/ux/capturas-r5-4-a/` (22): odontograma-cargando-1024.webp, odontograma-cargando-1440.webp, odontograma-cargando-320.webp, odontograma-cargando-375.webp, odontograma-cargando-768.webp, odontograma-desactualizado-1024.webp, odontograma-desactualizado-1440.webp, odontograma-desactualizado-320.webp, odontograma-desactualizado-375.webp, odontograma-desactualizado-768.webp, odontograma-fallo-otra-pieza-1440.webp, odontograma-superficie-1024.webp, odontograma-superficie-1440.webp, odontograma-superficie-320.webp, odontograma-superficie-375.webp, odontograma-superficie-768.webp, plan-aviso-otro-plan-1024.webp, plan-aviso-otro-plan-1440.webp, plan-aviso-otro-plan-320.webp, plan-aviso-otro-plan-375.webp, plan-aviso-otro-plan-768.webp, plan-cargando-1440.webp
- `docs/ux/capturas-r5-4-a2/` (46): aviso-error-1024.webp, aviso-error-1440.webp, aviso-error-320.webp, aviso-error-375.webp, aviso-error-768.webp, aviso-guardado-1024.webp, aviso-guardado-1440.webp, aviso-guardado-320.webp, aviso-guardado-375.webp, aviso-guardado-768.webp, aviso-guardando-1024.webp, aviso-guardando-1440.webp, aviso-guardando-320.webp, aviso-guardando-375.webp, aviso-guardando-768.webp, aviso-incierto-1024.webp, aviso-incierto-1440.webp, aviso-incierto-320.webp, aviso-incierto-375.webp, aviso-incierto-768.webp, aviso-otro-paciente-1024.webp, aviso-otro-paciente-1440.webp, aviso-otro-paciente-320.webp, aviso-otro-paciente-375.webp, aviso-otro-paciente-768.webp, dialogo-alergia-375.webp, dialogo-anamnesis-375.webp, dialogo-atencion-375.webp, dialogo-diagnostico-375.webp, dialogo-guardando-1024.webp, dialogo-guardando-1440.webp, dialogo-guardando-320.webp, dialogo-guardando-375.webp, dialogo-guardando-768.webp, dialogo-hallazgo-1024.webp, dialogo-hallazgo-1440.webp, dialogo-hallazgo-320.webp, dialogo-hallazgo-375.webp, dialogo-hallazgo-768.webp, dialogo-otra-pieza-1440.webp, dialogo-plan-375.webp, formulario-incierto-1024.webp, formulario-incierto-1440.webp, formulario-incierto-320.webp, formulario-incierto-375.webp, formulario-incierto-768.webp
- `docs/ux/capturas-r5-4-b-propuesta/` (74): actual-adulta-1024.webp, actual-adulta-1440.webp, actual-adulta-320.webp, actual-adulta-375.webp, actual-adulta-768.webp, actual-pieza-1024.webp, actual-pieza-1440.webp, actual-pieza-320.webp, actual-pieza-375.webp, actual-pieza-768.webp, actual-temporal-1024.webp, actual-temporal-1440.webp, actual-temporal-320.webp, actual-temporal-375.webp, actual-temporal-768.webp, condicion-ausente.webp, condicion-caries.webp, condicion-corona.webp, condicion-endodoncia.webp, condicion-extraccion-indicada.webp, condicion-fractura.webp, condicion-implante.webp, condicion-obturacion.webp, condicion-resto-radicular.webp, condicion-sano.webp, condicion-sellante.webp, condiciones-todas.webp, propuesta-adulta-1024.webp, propuesta-adulta-1440.webp, propuesta-adulta-320.webp, propuesta-adulta-375.webp, propuesta-adulta-768.webp, propuesta-alternativa-arcada-completa-1024.webp, propuesta-estados-guardado-1440.webp, propuesta-estados-guardado-375.webp, propuesta-foco-teclado-1440.webp, propuesta-leyenda-1024.webp, propuesta-leyenda-1440.webp, propuesta-leyenda-320.webp, propuesta-leyenda-375.webp, propuesta-leyenda-768.webp, propuesta-opciones-pieza-ausente-1440.webp, propuesta-opciones-pieza-ausente-375.webp, propuesta-pieza-ausente-1024.webp, propuesta-pieza-ausente-1440.webp, propuesta-pieza-ausente-320.webp, propuesta-pieza-ausente-375.webp, propuesta-pieza-ausente-768.webp, propuesta-pieza-seleccionada-1024.webp, propuesta-pieza-seleccionada-1440.webp, propuesta-pieza-seleccionada-320.webp, propuesta-pieza-seleccionada-375.webp, propuesta-pieza-seleccionada-768.webp, propuesta-pieza-sin-registro-1024.webp, propuesta-pieza-sin-registro-1440.webp, propuesta-pieza-sin-registro-320.webp, propuesta-pieza-sin-registro-375.webp, propuesta-pieza-sin-registro-768.webp, propuesta-sin-color-1440.webp, propuesta-superficie-seleccionada-1024.webp, propuesta-superficie-seleccionada-1440.webp, propuesta-superficie-seleccionada-320.webp, propuesta-superficie-seleccionada-375.webp, propuesta-superficie-seleccionada-768.webp, propuesta-temporal-1024.webp, propuesta-temporal-1440.webp, propuesta-temporal-320.webp, propuesta-temporal-375.webp, propuesta-temporal-768.webp, propuesta-varios-hallazgos-1024.webp, propuesta-varios-hallazgos-1440.webp, propuesta-varios-hallazgos-320.webp, propuesta-varios-hallazgos-375.webp, propuesta-varios-hallazgos-768.webp
- `docs/ux/capturas-r5-4-diagnostico/` (190): adenda-agregar-1024.webp, adenda-agregar-1440.webp, adenda-agregar-320.webp, adenda-agregar-375.webp, adenda-agregar-768.webp, atencion-abrir-1024.webp, atencion-abrir-1440.webp, atencion-abrir-320.webp, atencion-abrir-375.webp, atencion-abrir-768.webp, atencion-cerrada-1024.webp, atencion-cerrada-1440.webp, atencion-cerrada-320.webp, atencion-cerrada-375.webp, atencion-cerrada-768.webp, atencion-cerrada-completa-1024.webp, atencion-cerrada-completa-1440.webp, atencion-cerrada-completa-320.webp, atencion-cerrada-completa-375.webp, atencion-cerrada-completa-768.webp, atencion-en-curso-1024.webp, atencion-en-curso-1440.webp, atencion-en-curso-320.webp, atencion-en-curso-375.webp, atencion-en-curso-768.webp, atencion-en-curso-completa-1024.webp, atencion-en-curso-completa-1440.webp, atencion-en-curso-completa-320.webp, atencion-en-curso-completa-375.webp, atencion-en-curso-completa-768.webp, atencion-textos-largos-1024.webp, atencion-textos-largos-1440.webp, atencion-textos-largos-320.webp, atencion-textos-largos-375.webp, atencion-textos-largos-768.webp, atenciones-lista-1024.webp, atenciones-lista-1440.webp, atenciones-lista-320.webp, atenciones-lista-375.webp, atenciones-lista-768.webp, cierre-confirmar-1024.webp, cierre-confirmar-1440.webp, cierre-confirmar-320.webp, cierre-confirmar-375.webp, cierre-confirmar-768.webp, cierre-rechazado-1024.webp, cierre-rechazado-1440.webp, cierre-rechazado-320.webp, cierre-rechazado-375.webp, cierre-rechazado-768.webp, diagnostico-nuevo-1024.webp, diagnostico-nuevo-1440.webp, diagnostico-nuevo-320.webp, diagnostico-nuevo-375.webp, diagnostico-nuevo-768.webp, diagnosticos-1024.webp, diagnosticos-1440.webp, diagnosticos-320.webp, diagnosticos-375.webp, diagnosticos-768.webp, diagnosticos-historial-1024.webp, diagnosticos-historial-1440.webp, diagnosticos-historial-320.webp, diagnosticos-historial-375.webp, diagnosticos-historial-768.webp, error-atenciones-1024.webp, error-atenciones-1440.webp, error-atenciones-320.webp, error-atenciones-375.webp, error-atenciones-768.webp, error-diagnosticos-1024.webp, error-diagnosticos-1440.webp, error-diagnosticos-320.webp, error-diagnosticos-375.webp, error-diagnosticos-768.webp, error-odontograma-1024.webp, error-odontograma-1440.webp, error-odontograma-320.webp, error-odontograma-375.webp, error-odontograma-768.webp, error-planes-1024.webp, error-planes-1440.webp, error-planes-320.webp, error-planes-375.webp, error-planes-768.webp, linea-1024.webp, linea-1440.webp, linea-320.webp, linea-375.webp, linea-768.webp, linea-registro-abierto-1024.webp, linea-registro-abierto-1440.webp, linea-registro-abierto-320.webp, linea-registro-abierto-375.webp, linea-registro-abierto-768.webp, odontograma-1024.webp, odontograma-1440.webp, odontograma-320.webp, odontograma-375.webp, odontograma-768.webp, odontograma-pieza-1024.webp, odontograma-pieza-1440.webp, odontograma-pieza-320.webp, odontograma-pieza-375.webp, odontograma-pieza-768.webp, odontograma-superficie-1024.webp, odontograma-superficie-1440.webp, odontograma-superficie-320.webp, odontograma-superficie-375.webp, odontograma-superficie-768.webp, odontograma-temporal-1024.webp, odontograma-temporal-1440.webp, odontograma-temporal-320.webp, odontograma-temporal-375.webp, odontograma-temporal-768.webp, plan-cancelar-1024.webp, plan-cancelar-1440.webp, plan-cancelar-320.webp, plan-cancelar-375.webp, plan-cancelar-768.webp, plan-detalle-1024.webp, plan-detalle-1440.webp, plan-detalle-320.webp, plan-detalle-375.webp, plan-detalle-768.webp, plan-item-nuevo-1024.webp, plan-item-nuevo-1440.webp, plan-item-nuevo-320.webp, plan-item-nuevo-375.webp, plan-item-nuevo-768.webp, planes-lista-1024.webp, planes-lista-1440.webp, planes-lista-320.webp, planes-lista-375.webp, planes-lista-768.webp, planes-solo-lectura-1024.webp, planes-solo-lectura-1440.webp, planes-solo-lectura-320.webp, planes-solo-lectura-375.webp, planes-solo-lectura-768.webp, procedimiento-registrar-1024.webp, procedimiento-registrar-1440.webp, procedimiento-registrar-320.webp, procedimiento-registrar-375.webp, procedimiento-registrar-768.webp, propuesta-atencion-1024.webp, propuesta-atencion-1440.webp, propuesta-atencion-320.webp, propuesta-atencion-375.webp, propuesta-atencion-768.webp, propuesta-evoluciones-1024.webp, propuesta-evoluciones-1440.webp, propuesta-evoluciones-320.webp, propuesta-evoluciones-375.webp, propuesta-evoluciones-768.webp, propuesta-odontograma-1024.webp, propuesta-odontograma-1440.webp, propuesta-odontograma-320.webp, propuesta-odontograma-375.webp, propuesta-odontograma-768.webp, propuesta-plan-1024.webp, propuesta-plan-1440.webp, propuesta-plan-320.webp, propuesta-plan-375.webp, propuesta-plan-768.webp, propuesta-relaciones-1024.webp, propuesta-relaciones-1440.webp, propuesta-relaciones-320.webp, propuesta-relaciones-375.webp, propuesta-relaciones-768.webp, vacio-atenciones-1024.webp, vacio-atenciones-1440.webp, vacio-atenciones-320.webp, vacio-atenciones-375.webp, vacio-atenciones-768.webp, vacio-diagnosticos-1024.webp, vacio-diagnosticos-1440.webp, vacio-diagnosticos-320.webp, vacio-diagnosticos-375.webp, vacio-diagnosticos-768.webp, vacio-odontograma-1024.webp, vacio-odontograma-1440.webp, vacio-odontograma-320.webp, vacio-odontograma-375.webp, vacio-odontograma-768.webp, vacio-planes-1024.webp, vacio-planes-1440.webp, vacio-planes-320.webp, vacio-planes-375.webp, vacio-planes-768.webp
- `docs/ux/capturas-r5/` (289): doc-anulado-1024.webp, doc-anulado-1440.webp, doc-anulado-320.webp, doc-anulado-375.webp, doc-anulado-768.webp, doc-borrador-1024.webp, doc-borrador-1440.webp, doc-borrador-320.webp, doc-borrador-375.webp, doc-borrador-768.webp, doc-catalogo-1024.webp, doc-catalogo-1440.webp, doc-catalogo-320.webp, doc-catalogo-375.webp, doc-catalogo-768.webp, doc-catalogo-error-1024.webp, doc-catalogo-error-1440.webp, doc-catalogo-error-320.webp, doc-catalogo-error-375.webp, doc-catalogo-error-768.webp, doc-catalogo-vacio-1024.webp, doc-catalogo-vacio-1440.webp, doc-catalogo-vacio-320.webp, doc-catalogo-vacio-375.webp, doc-catalogo-vacio-768.webp, doc-expirado-1024.webp, doc-expirado-1440.webp, doc-expirado-320.webp, doc-expirado-375.webp, doc-expirado-768.webp, doc-firmado-1024.webp, doc-firmado-1440.webp, doc-firmado-320.webp, doc-firmado-375.webp, doc-firmado-768.webp, doc-firmado-inicio-1024.webp, doc-firmado-inicio-1440.webp, doc-firmado-inicio-320.webp, doc-firmado-inicio-375.webp, doc-firmado-inicio-768.webp, doc-nuevo-1024.webp, doc-nuevo-1440.webp, doc-nuevo-320.webp, doc-nuevo-375.webp, doc-nuevo-768.webp, doc-nuevo-menor-1024.webp, doc-nuevo-menor-1440.webp, doc-nuevo-menor-320.webp, doc-nuevo-menor-375.webp, doc-nuevo-menor-768.webp, doc-paciente-1024.webp, doc-paciente-1440.webp, doc-paciente-320.webp, doc-paciente-375.webp, doc-paciente-768.webp, doc-paciente-cargando-1024.webp, doc-paciente-cargando-1440.webp, doc-paciente-cargando-320.webp, doc-paciente-cargando-375.webp, doc-paciente-cargando-768.webp, doc-paciente-error-1024.webp, doc-paciente-error-1440.webp, doc-paciente-error-320.webp, doc-paciente-error-375.webp, doc-paciente-error-768.webp, doc-paciente-vacio-1024.webp, doc-paciente-vacio-1440.webp, doc-paciente-vacio-320.webp, doc-paciente-vacio-375.webp, doc-paciente-vacio-768.webp, doc-parcial-1024.webp, doc-parcial-1440.webp, doc-parcial-320.webp, doc-parcial-375.webp, doc-parcial-768.webp, doc-plantilla-1024.webp, doc-plantilla-1440.webp, doc-plantilla-320.webp, doc-plantilla-375.webp, doc-plantilla-768.webp, doc-por-revisar-1024.webp, doc-por-revisar-1440.webp, doc-por-revisar-320.webp, doc-por-revisar-375.webp, doc-por-revisar-768.webp, doc-rechazado-1024.webp, doc-rechazado-1440.webp, doc-rechazado-320.webp, doc-rechazado-375.webp, doc-rechazado-768.webp, doc-reglas-1024.webp, doc-reglas-1440.webp, doc-reglas-320.webp, doc-reglas-375.webp, doc-reglas-768.webp, doc-ventana-anular-1024.webp, doc-ventana-anular-1440.webp, doc-ventana-anular-320.webp, doc-ventana-anular-375.webp, doc-ventana-anular-768.webp, doc-ventana-firmar-1024.webp, doc-ventana-firmar-1440.webp, doc-ventana-firmar-320.webp, doc-ventana-firmar-375.webp, doc-ventana-firmar-768.webp, doc-ventana-sesion-1024.webp, doc-ventana-sesion-1440.webp, doc-ventana-sesion-320.webp, doc-ventana-sesion-375.webp, doc-ventana-sesion-768.webp, doc-verificado-1024.webp, doc-verificado-1440.webp, doc-verificado-320.webp, doc-verificado-375.webp, doc-verificado-768.webp, doc-version-1024.webp, doc-version-1440.webp, doc-version-320.webp, doc-version-375.webp, doc-version-768.webp, hc-anamnesis-1024.webp, hc-anamnesis-1440.webp, hc-anamnesis-320.webp, hc-anamnesis-375.webp, hc-anamnesis-768.webp, hc-anamnesis-vacia-1024.webp, hc-anamnesis-vacia-1440.webp, hc-anamnesis-vacia-320.webp, hc-anamnesis-vacia-375.webp, hc-anamnesis-vacia-768.webp, hc-atencion-cerrada-1024.webp, hc-atencion-cerrada-1440.webp, hc-atencion-cerrada-320.webp, hc-atencion-cerrada-375.webp, hc-atencion-cerrada-768.webp, hc-atencion-en-curso-1024.webp, hc-atencion-en-curso-1440.webp, hc-atencion-en-curso-320.webp, hc-atencion-en-curso-375.webp, hc-atencion-en-curso-768.webp, hc-atenciones-1024.webp, hc-atenciones-1440.webp, hc-atenciones-320.webp, hc-atenciones-375.webp, hc-atenciones-768.webp, hc-cargando-1024.webp, hc-cargando-1440.webp, hc-cargando-320.webp, hc-cargando-375.webp, hc-cargando-768.webp, hc-diagnosticos-1024.webp, hc-diagnosticos-1440.webp, hc-diagnosticos-320.webp, hc-diagnosticos-375.webp, hc-diagnosticos-768.webp, hc-documentos-1024.webp, hc-documentos-1440.webp, hc-documentos-320.webp, hc-documentos-375.webp, hc-documentos-768.webp, hc-error-1024.webp, hc-error-1440.webp, hc-error-320.webp, hc-error-375.webp, hc-error-768.webp, hc-inactivo-1024.webp, hc-inactivo-1440.webp, hc-inactivo-320.webp, hc-inactivo-375.webp, hc-inactivo-768.webp, hc-inicio-1024.webp, hc-inicio-1440.webp, hc-inicio-320.webp, hc-inicio-375.webp, hc-inicio-768.webp, hc-linea-1024.webp, hc-linea-1440.webp, hc-linea-320.webp, hc-linea-375.webp, hc-linea-768.webp, hc-odontograma-1024.webp, hc-odontograma-1440.webp, hc-odontograma-320.webp, hc-odontograma-375.webp, hc-odontograma-768.webp, hc-odontograma-pieza-1024.webp, hc-odontograma-pieza-1440.webp, hc-odontograma-pieza-320.webp, hc-odontograma-pieza-375.webp, hc-odontograma-pieza-768.webp, hc-ortodoncia-1024.webp, hc-ortodoncia-1440.webp, hc-ortodoncia-320.webp, hc-ortodoncia-375.webp, hc-ortodoncia-768.webp, hc-plan-detalle-1024.webp, hc-plan-detalle-1440.webp, hc-plan-detalle-320.webp, hc-plan-detalle-375.webp, hc-plan-detalle-768.webp, hc-planes-1024.webp, hc-planes-1440.webp, hc-planes-320.webp, hc-planes-375.webp, hc-planes-768.webp, hc-resumen-1024.webp, hc-resumen-1440.webp, hc-resumen-320.webp, hc-resumen-375.webp, hc-resumen-768.webp, hc-seccion-error-1024.webp, hc-seccion-error-1440.webp, hc-seccion-error-320.webp, hc-seccion-error-375.webp, hc-seccion-error-768.webp, hc-sin-abrir-1024.webp, hc-sin-abrir-1440.webp, hc-sin-abrir-320.webp, hc-sin-abrir-375.webp, hc-sin-abrir-768.webp, hc-sin-alertas-1024.webp, hc-sin-alertas-1440.webp, hc-sin-alertas-320.webp, hc-sin-alertas-375.webp, hc-sin-alertas-768.webp, hc-ventana-adenda-1024.webp, hc-ventana-adenda-1440.webp, hc-ventana-adenda-320.webp, hc-ventana-adenda-375.webp, hc-ventana-adenda-768.webp, hc-ventana-anamnesis-1024.webp, hc-ventana-anamnesis-1440.webp, hc-ventana-anamnesis-320.webp, hc-ventana-anamnesis-375.webp, hc-ventana-anamnesis-768.webp, hc-ventana-cerrar-1024.webp, hc-ventana-cerrar-1440.webp, hc-ventana-cerrar-320.webp, hc-ventana-cerrar-375.webp, hc-ventana-cerrar-768.webp, hc-ventana-diagnostico-1024.webp, hc-ventana-diagnostico-1440.webp, hc-ventana-diagnostico-320.webp, hc-ventana-diagnostico-375.webp, hc-ventana-diagnostico-768.webp, hc-ventana-procedimiento-1024.webp, hc-ventana-procedimiento-1440.webp, hc-ventana-procedimiento-320.webp, hc-ventana-procedimiento-375.webp, hc-ventana-procedimiento-768.webp, propuesta-documento-1440.webp, propuesta-documento-375.webp, propuesta-documento-768.webp, propuesta-documentos-1440.webp, propuesta-documentos-375.webp, propuesta-documentos-768.webp, propuesta-historia-1440.webp, propuesta-historia-375.webp, propuesta-historia-768.webp, rol-admin-doc-1024.webp, rol-admin-doc-1440.webp, rol-admin-doc-320.webp, rol-admin-doc-375.webp, rol-admin-doc-768.webp, rol-admin-doc-paciente-1024.webp, rol-admin-doc-paciente-1440.webp, rol-admin-doc-paciente-320.webp, rol-admin-doc-paciente-375.webp, rol-admin-doc-paciente-768.webp, rol-admin-historia-1024.webp, rol-admin-historia-1440.webp, rol-admin-historia-320.webp, rol-admin-historia-375.webp, rol-admin-historia-768.webp, rol-auxiliar-doc-1024.webp, rol-auxiliar-doc-1440.webp, rol-auxiliar-doc-320.webp, rol-auxiliar-doc-375.webp, rol-auxiliar-doc-768.webp, rol-auxiliar-historia-1024.webp, rol-auxiliar-historia-1440.webp, rol-auxiliar-historia-320.webp, rol-auxiliar-historia-375.webp, rol-auxiliar-historia-768.webp, rol-odontologo-doc-1024.webp, rol-odontologo-doc-1440.webp, rol-odontologo-doc-320.webp, rol-odontologo-doc-375.webp, rol-odontologo-doc-768.webp
