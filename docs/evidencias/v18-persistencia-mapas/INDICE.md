# V18 — Persistencia de mapas y PDF base por versión (evidencias)

Entorno aislado: PostgreSQL 57432, base `sonrisa_v18` (nueva, Flyway V1→V18), backend 8082 sin directorio global de mapas, ng serve 4300.
Datos sintéticos. PDFs con formatos privados del consultorio: NO versionar (`docs/` está fuera de Git).

- `datos/flyway.txt` — últimas migraciones aplicadas (18 template fidelity assets).
- `datos/db_before_restart.txt` — activos persistidos por versión (hashes DOCX/mapa/PDF base) antes del reinicio.
- Reinicio del backend (PID 2140 → 16004): storage idéntico (sha256 de los 4 archivos) y versiones recuperadas en la UI.
- `datos/db_docs.txt`, `datos/db_historical_vs_new.txt` — hashes congelados en cada documento = hashes de la versión con que se emitió.
- `datos/newversion_run.txt` — v1 aprobada rechaza re-adjuntar (409); v2 creada con mapa distinto; v1 intacta (`same=true`).
- `datos/historico_run.txt` — documento emitido con v1, firmado tras aprobar v2: conserva v1, `valid=true`.
- `datos/cond_v2_run.txt`, `datos/orto1_run.txt` — emisión + firma + verificación.
- `datos/reverify_after_restore.txt` — verificación de integridad tras restaurar el archivo alterado; `datos/audit.txt` — eventos TEMPLATE_FIDELITY_*.
- `pdf/` + `sha256_pdfs_descargados.txt` — PDFs descargados y su SHA-256 (coinciden con `unsigned_pdf_sha256`/`final_pdf_sha256` de la BD).
- Capturas Chrome: panel «Mapa de campos y PDF base» (persistido, fijado tras aprobar) y detección de PDF base alterado.

Observación: dos conversiones LibreOffice del mismo DOCX dan PDF base de distinto hash (929c… vs 39ba…): confirma por qué el PDF base se persiste.
Observación previa a V18 (no corregida): una firma con PNG corrupto responde 500 en lugar de 4xx.
Límite: fidelidad contra Word NO certificada (solo LibreOffice).
