-- Sign-in uses a username; the e-mail becomes optional contact data. No audit object is touched.
-- docs/operacion/preview-usernames.sql shows beforehand, without changing anything, the name every account will get.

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

ALTER TABLE app_user ADD COLUMN username varchar(40);
UPDATE app_user u SET username = a.username FROM username_assignment a WHERE a.user_id = u.id;
ALTER TABLE app_user
    ALTER COLUMN username SET NOT NULL,
    ALTER COLUMN email DROP NOT NULL,
    ADD CONSTRAINT app_user_username_format CHECK (username ~ '^[a-z0-9._-]{3,40}$'),
    ADD CONSTRAINT app_user_username_unique UNIQUE (username);

-- Stored sessions are indexed by the old identifier: everybody signs in again.
DELETE FROM spring_session;
