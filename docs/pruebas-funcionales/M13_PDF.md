# M13. PDF

Fecha: 2026-12-25. HEAD `b17224d`. Rol: DENTIST (`odontologo.demo@consultorio.test`). Frontend, backend y PostgreSQL locales reales. Datos ficticios.

**Estado: PARCIAL**

## Pruebas

| ID | Prueba | Resultado |
|---|---|---|
| M13-01 | Visor interno (borrador y firmado) | Aprobada |
| M13-02 | Verificar integridad | Aprobada: emitido, evidencias y final coinciden |
| M13-03 | Descarga por API | Aprobada: adjunto, `no-store`, 21 752 bytes |
| M13-04 | Botón de descarga | No verificado: el navegador conectado no informó el evento |
| M13-05 | PDF abierto 5 minutos sin actividad | Aprobada: se cierra el visor, API 401 y pantalla «Sesión bloqueada» |

## Pendiente o no probado
Si desplazarse dentro del visor cuenta como actividad. Si no cuenta, una lectura larga bloquearía al usuario: no se probó.

## Evidencia
`evidencias/m13/`
