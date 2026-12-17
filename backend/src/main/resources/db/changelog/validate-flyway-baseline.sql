DO $baseline$
DECLARE
    accounts regclass := to_regclass('public.customer_accounts');
    tokens regclass := to_regclass('public.email_verification_tokens');
    accounts_applied boolean;
    tokens_applied boolean;
    actual text[];
BEGIN
    SELECT COALESCE(bool_or(id = 'create-customer-accounts'), false),
           COALESCE(bool_or(id = 'create-email-verification-tokens'), false)
      INTO accounts_applied, tokens_applied
      FROM public.databasechangelog
     WHERE author = 'godateer' AND filename = 'db/changelog/db.changelog-master.xml';

    -- Future changesets own schema evolution once the transition is complete.
    IF accounts_applied AND tokens_applied THEN
        RETURN;
    END IF;

    IF to_regclass('public.flyway_schema_history') IS NULL THEN
        IF (accounts IS NOT NULL) <> accounts_applied OR tokens IS NOT NULL THEN
            RAISE EXCEPTION 'Liquibase baseline refused: untracked account or token tables without Flyway history';
        END IF;
        RETURN;
    END IF;

    IF accounts IS NULL OR tokens IS NULL THEN
        RAISE EXCEPTION 'Liquibase baseline refused: Flyway history exists but the V1/V2 tables are incomplete';
    END IF;

    IF (SELECT array_agg(version || ':' || script ORDER BY version)
          FROM public.flyway_schema_history WHERE version IS NOT NULL AND success AND type = 'SQL')
       IS DISTINCT FROM ARRAY['1:V1__create_customer_accounts.sql', '2:V2__create_email_verification_tokens.sql']
       OR EXISTS (SELECT FROM public.flyway_schema_history WHERE NOT success OR (version IS NOT NULL AND type <> 'SQL')) THEN
        RAISE EXCEPTION 'Liquibase baseline refused: expected successful Flyway V1 and V2 history';
    END IF;

    IF (SELECT count(*) FROM pg_class WHERE oid IN (accounts, tokens)
        AND relkind = 'r' AND relpersistence = 'p' AND NOT relispartition) <> 2 THEN
        RAISE EXCEPTION 'Liquibase baseline refused: expected two ordinary permanent V1/V2 tables';
    END IF;

    SELECT array_agg(format('%s.%s:%s:%s:%s:%s:%s', c.relname, a.attname,
                            format_type(a.atttypid, a.atttypmod), a.attnotnull,
                            a.attidentity, COALESCE(coll.collname, ''), a.atthasdef)
                     ORDER BY c.relname COLLATE "C", a.attnum)
      INTO actual
      FROM pg_attribute a JOIN pg_class c ON c.oid = a.attrelid
      LEFT JOIN pg_collation coll ON coll.oid = a.attcollation AND coll.collnamespace = 'pg_catalog'::regnamespace
     WHERE a.attrelid IN (accounts, tokens) AND a.attnum > 0 AND NOT a.attisdropped;
    IF actual IS DISTINCT FROM ARRAY[
        'customer_accounts.id:bigint:t:a::f',
        'customer_accounts.name:character varying(200):t::default:f',
        'customer_accounts.email:character varying(254):t::default:f',
        'customer_accounts.normalized_email:character varying(254):t::C:f',
        'customer_accounts.password_hash:text:t::default:f',
        'customer_accounts.role:character varying(32):t::default:f',
        'customer_accounts.email_verified_at:timestamp with time zone:f:::f',
        'email_verification_tokens.account_id:bigint:t:::f',
        'email_verification_tokens.token_hash:bytea:t:::f',
        'email_verification_tokens.expires_at:timestamp with time zone:t:::f'
    ] THEN
        RAISE EXCEPTION 'Liquibase baseline refused: V1/V2 columns, types, nullability, identity, defaults or collation differ';
    END IF;

    SELECT array_agg(format('%s.%s:%s', c.relname, con.conname, pg_get_constraintdef(con.oid))
                     ORDER BY con.conname COLLATE "C")
      INTO actual
      FROM pg_constraint con JOIN pg_class c ON c.oid = con.conrelid
     WHERE con.conrelid IN (accounts, tokens) AND con.contype IN ('p', 'u', 'f', 'c', 'x')
       AND con.convalidated;
    IF actual IS DISTINCT FROM ARRAY[
        'customer_accounts.customer_accounts_pkey:PRIMARY KEY (id)',
        'email_verification_tokens.email_verification_tokens_account_id_fkey:FOREIGN KEY (account_id) REFERENCES customer_accounts(id) ON DELETE CASCADE',
        'email_verification_tokens.email_verification_tokens_pkey:PRIMARY KEY (account_id)',
        'email_verification_tokens.email_verification_tokens_token_hash_check:CHECK ((octet_length(token_hash) = 32))',
        'email_verification_tokens.email_verification_tokens_token_hash_key:UNIQUE (token_hash)',
        'customer_accounts.uq_customer_accounts_normalized_email:UNIQUE (normalized_email)'
    ] OR EXISTS (
        SELECT FROM pg_index WHERE indrelid IN (accounts, tokens) AND indisunique AND NOT indisvalid
    ) THEN
        RAISE EXCEPTION 'Liquibase baseline refused: V1/V2 primary, unique, foreign or check constraints differ';
    END IF;

    IF NOT EXISTS (
        SELECT FROM pg_sequence
         WHERE seqrelid = to_regclass(pg_get_serial_sequence('public.customer_accounts', 'id'))
           AND seqtypid = 'bigint'::regtype AND seqstart = 1 AND seqincrement = 1
           AND seqmin = 1 AND seqmax = 9223372036854775807 AND seqcache = 1 AND NOT seqcycle
    ) THEN
        RAISE EXCEPTION 'Liquibase baseline refused: V1 account identity sequence differs';
    END IF;
END
$baseline$;
