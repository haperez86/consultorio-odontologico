# Escenario 2 — número físico en historia legada (Chrome, base sonrisa_v19)
Paciente DEV-V19-0007 con historia insertada sin número (record_number NULL), sin tocar triggers ni constraints de V17.

1. Al abrir la historia: 'Sin número asignado' + botón 'Asignar número…' (no se asignó solo).
2. Formulario: con origen 'historia física' y número escrito pero sin la casilla de confirmación el botón 'Asignar número' está deshabilitado (también al inicio, sin datos).
3. Número FIS-LEG-0007 + casilla 'Entiendo que el número es permanente…' + 'Asignar número': la UI muestra 'FIS-LEG-0007 · De la historia física' y el formulario desaparece.
   (La lectura de estado del botón justo después de marcar la casilla devolvió 'deshabilitado' por la detección de cambios de Angular; el envío sí se habilitó porque la asignación se concretó.)

BD tras asignar:
FIS-LEG-0007 | PHYSICAL | t | t
Segundo intento (odontólogo, API): físico FIS-LEG-9999 -> 409 'La historia clínica ya tiene su número asignado y no se puede modificar.'; automático -> 409 igual.
Usuario sin permiso (asistente) sobre historia legada DEV-V19-0008 -> 403; la historia sigue sin número:
t
Protecciones V17 activas (UPDATE directo sobre el número ya asignado, sin desactivar nada):
- cambiar el número -> ERROR: the clinical record number is permanent
- poner NULL -> ERROR: the clinical record number is permanent
trigger | clinical_record_number_guard_trg | O

Auditoría de la asignación:
CLINICAL_RECORD_NUMBER_ASSIGNED | SUCCESS
CLINICAL_RECORD_NUMBER_ASSIGNED | SUCCESS
CLINICAL_RECORD_NUMBER_ASSIGNED | SUCCESS
