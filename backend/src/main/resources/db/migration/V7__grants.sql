-- Permisos minimos del rol de ejecucion. La ejecuta Flyway como sonrisa_migrator (propietario).
-- Placeholders: spring.flyway.placeholders.app_role=sonrisa_app ; ${flyway:defaultSchema} lo da Flyway (tambien en esquemas it_<random>).
-- Minimo DML segun el SQL real del codigo (sin DELETE donde no se usa; sin INSERT/DELETE en clinic, fila unica sembrada).
GRANT USAGE ON SCHEMA ${flyway:defaultSchema} TO ${app_role};
GRANT SELECT                         ON app_role, app_permission, app_role_permission, flyway_schema_history TO ${app_role};
GRANT SELECT, INSERT, UPDATE         ON app_user, clinic_professional, stored_file TO ${app_role};
GRANT SELECT, INSERT, DELETE         ON app_user_role TO ${app_role};
GRANT SELECT, INSERT, UPDATE, DELETE ON spring_session, spring_session_attributes TO ${app_role};
GRANT SELECT, UPDATE                 ON clinic TO ${app_role};
GRANT SELECT, INSERT                 ON audit_event TO ${app_role};   -- SIN UPDATE/DELETE/TRUNCATE/TRIGGER/REFERENCES
-- Regla: cada migracion futura concede de forma explicita lo que la app necesite; nada por defecto.
-- Nota: la identidad de audit_event es GENERATED ALWAYS AS IDENTITY: el INSERT no exige USAGE sobre su secuencia.
