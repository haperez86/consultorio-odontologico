-- Read only: shows the username V37 will give to each account. Run it with psql BEFORE applying the migration:
--   psql -h localhost -U <owner> -d <database> -f docs/operacion/preview-usernames.sql
-- Everything happens in a temporary table and is rolled back.
BEGIN;

CREATE TEMP TABLE username_assignment (user_id uuid PRIMARY KEY, username varchar(40) NOT NULL UNIQUE) ON COMMIT DROP;

DO $$
DECLARE
    account   record;
    base      text;
    candidate text;
    n         integer;
BEGIN
    FOR account IN SELECT id, email FROM app_user ORDER BY created_at, id LOOP
        -- Part before the @, without accents and without any other character the username does not allow.
        base := regexp_replace(translate(lower(split_part(account.email, '@', 1)),
                'áàäâãéèëêíìïîóòöôõúùüûñç', 'aaaaaeeeeiiiiooooouuuunc'), '[^a-z0-9._-]', '', 'g');
        IF length(base) < 3 THEN
            base := 'usuario';
        END IF;
        candidate := left(base, 40);
        n := 1;
        WHILE EXISTS (SELECT 1 FROM username_assignment a WHERE a.username = candidate) LOOP
            n := n + 1;
            candidate := left(base, 40 - length(n::text)) || n;
        END LOOP;
        INSERT INTO username_assignment (user_id, username) VALUES (account.id, candidate);
    END LOOP;
END $$;

SELECT u.display_name, u.email, a.username
FROM username_assignment a JOIN app_user u ON u.id = a.user_id
ORDER BY a.username;

ROLLBACK;
