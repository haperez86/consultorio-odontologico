# Documentos con fidelidad: pendientes y plan (rama `fix/redisenio-documentos-fidelidad`)

Estado tras B4. Ningún formato se declara «completamente funcional» mientras haya elementos de esta lista sin resolver.

## Defectos conocidos (heredados de B2)

| # | Defecto | Efecto hoy | Plan de corrección |
|---|---------|------------|--------------------|
| D1 | Declaración «Yo, ____ identificado(a) con documento N.° ____» | El nombre y el documento del declarante no se diligencian (deben salir del paciente o, si es menor, del representante). | Nuevo tipo de ubicación `INLINE_BLANK`: huecos de subrayado dentro de un párrafo, localizados por el texto que los rodea (antes y después). Claves `declaration.name` y `declaration.document`, tomadas del firmante de la columna del paciente o del representante. Pruebas con ambos formatos reales y con el menor. |
| D2 | Casillas y opciones seleccionables (☐ Sí / ☐ No, AUTORIZO / NO AUTORIZO) | No se marcan. Regla: solo reflejan decisiones clínicas confirmadas por el odontólogo; nunca hay opción marcada por defecto ni inventada. | Tipo `CHECKBOX`: se ubica el glifo de la casilla por su etiqueta y se dibuja una marca dentro de su caja. Las respuestas clínicas las confirma el odontólogo; las autorizaciones (fotografías, etc.) las decide el firmante al firmar, no el sistema. |
| D3 | Líneas cortas en Ortodoncia (≈65 pt) y espacio de firma pequeño (≈75 × 27 pt) | Los nombres largos se extienden (`EXTENDED`) hacia el espacio libre y la firma se reduce. | Pedir al consultorio aprobar un ajuste de plantilla (líneas más largas, espacio de firma de al menos 120 × 40 pt). No se altera el original sin su aprobación. |
| D4 | Página 6 de Conductos vacía con marca de agua | Se conserva tal cual. | Decisión del consultorio. |
| D5 | Sin PDF de referencia exportado desde Word | No se puede afirmar fidelidad visual completa. | Solicitar al consultorio los PDF exportados desde Word (o aprobar los de LibreOffice) y compararlos página a página. |

## Dependencias de V16 (no aplicado)

- Resolvedor real de `clinic_professional` ligado a `app_user` (hoy `PendingLinkProfessionalResolver` devuelve `LINK_MODEL_UNAVAILABLE` y bloquea la emisión y la firma profesional).
- Permiso `professional:link` y pantalla del administrador para asociar y completar el perfil.

## Estado de B5 (almacenamiento, integridad y trazabilidad)

Hecho sin cambios de esquema: la verificación de un documento comprueba también el DOCX original de la versión de plantilla usada y cada imagen de firma (registro, hash y bytes); cada PDF del camino de fidelidad registra los hashes del original, del PDF base y del mapa con que se hizo; la firma se rechaza si el mapa cambió desde la emisión; el DOCX original de la versión usada se descarga con `GET /api/patient-documents/{id}/pdf?file=original` (permiso `document:read`, hash verificado, evento y auditoría).

Sigue bloqueado hasta V17: **conservar el PDF base como archivo propio relacionado con la versión** y **conservar el mapa por versión**. Mientras tanto el PDF base se identifica por su hash dentro de cada PDF y se puede regenerar del DOCX original.

## Dependencias de V17 (propuesta aparte: `V17__template_fidelity_assets.DRAFT_NO_APLICADO.sql`, fuera del repositorio)

- Guardar el mapa de campos y de áreas de firma por versión de plantilla (hoy se lee de archivos revisados: `sonrisa.documents.fidelity.fieldmaps-dir`, un `<CODIGO>.fieldmap.json` por plantilla, fuera del repositorio).
- Guardar el PDF base de cada versión (hoy se reconvierte y se cachea en memoria por hash del DOCX).

## Otros pendientes

- Validar el flujo completo en Linux (JDK 21 + LibreOffice 26.8 en la distribución de pruebas) y comparar con Windows.
- Pantallas de revisión del mapa de campos y de datos clínicos (B6).
- Número de historia clínica: no existe como dato en la ficha; hoy lo confirma el odontólogo en el campo `record_number`.
