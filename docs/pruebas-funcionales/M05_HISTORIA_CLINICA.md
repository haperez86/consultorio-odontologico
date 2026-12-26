# M05. Historia clínica

Fecha: 2026-12-25. HEAD `b17224d`. Rol: DENTIST (`odontologo.demo@consultorio.test`). Frontend, backend y PostgreSQL locales reales. Datos ficticios.

**Estado: PARCIAL**

## Pruebas

| ID | Prueba | Resultado |
|---|---|---|
| M05-01 | Abrir historia | Aprobada: 201, número HC-000003 |
| M05-02 | Anamnesis, alergia y medicamento | Aprobada: persisten y aparecen en la banda de alertas |
| M05-03 | Línea de tiempo | Aprobada: 13 registros con títulos y enlaces |
| M05-04 | Cambiar de paciente con respuestas retrasadas 5 s (resumen, anamnesis, odontograma, línea) | Aprobada: ningún dato cruzado. La navegación se simuló con la API de historial |
| M05-05 | Ortodoncia | Solo lectura: 0 de 5 datos confirmados |

## Pendiente o no probado
Editar versiones, finalizar alergias y medicamentos, confirmar ortodoncia. La banda de alertas sigue sin aprobación clínica.

## Evidencia
`evidencias/m05/`

## ASSISTANT (`auxiliar.demo@consultorio.test`)

| ID | Prueba | Resultado |
|---|---|---|
| M05-A01 | Historia, odontograma, línea de tiempo y atenciones | Aprobada: 403 y pantalla «Sin acceso» |
