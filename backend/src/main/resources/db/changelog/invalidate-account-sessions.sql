CREATE FUNCTION public.invalidate_account_sessions() RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.role IS DISTINCT FROM OLD.role OR NEW.enabled IS DISTINCT FROM OLD.enabled THEN
        NEW.auth_version := OLD.auth_version + 1;
        UPDATE public.customer_refresh_sessions
        SET revoked_at = clock_timestamp()
        WHERE account_id = OLD.id AND revoked_at IS NULL;
    END IF;
    RETURN NEW;
END;
$$;
