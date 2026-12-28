-- Owner decision (2026-12-28): the initial catalog has eight services. Names only: no prices, durations or
-- descriptions are invented. A service the clinic already created with the same name is left as it is.
INSERT INTO service (id, name, name_key) VALUES
    ('0d6f1c1e-6a0b-4d6e-9d0a-000000000007', 'Ortodoncia', 'ortodoncia'),
    ('0d6f1c1e-6a0b-4d6e-9d0a-000000000008', 'Endodoncia (tratamiento de conductos)', 'endodoncia (tratamiento de conductos)')
ON CONFLICT (name_key) DO NOTHING;
