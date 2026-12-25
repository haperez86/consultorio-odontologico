-- Solo lectura: cuentas con roles en conflicto. Devuelve cantidades; no muestra nombres, correos ni hashes.
--   psql -h localhost -U sonrisa_app -d sonrisa_dev -f check-dentist-accounts.sql   (contrasena interactiva)
BEGIN READ ONLY;
WITH cuentas AS (
  SELECT u.enabled, u.must_change_password,
         EXISTS (SELECT 1 FROM public.app_user_role r WHERE r.user_id = u.id AND r.role_code = 'ADMIN')   AS admin,
         EXISTS (SELECT 1 FROM public.app_user_role r WHERE r.user_id = u.id AND r.role_code = 'DENTIST') AS dentist
  FROM public.app_user u
)
SELECT count(*) FILTER (WHERE admin AND dentist)                              AS admin_y_dentist,
       count(*) FILTER (WHERE admin AND dentist AND enabled)                  AS admin_y_dentist_activas,
       count(*) FILTER (WHERE dentist AND enabled)                            AS dentist_activas,
       count(*) FILTER (WHERE dentist AND NOT enabled)                        AS dentist_inactivas,
       count(*) FILTER (WHERE dentist AND enabled AND must_change_password)   AS dentist_activas_con_clave_temporal,
       CASE WHEN count(*) FILTER (WHERE admin AND dentist) > 0
              OR count(*) FILTER (WHERE dentist AND enabled) > 1 THEN 'SI' ELSE 'NO' END AS hay_conflictos
FROM cuentas;
ROLLBACK;
