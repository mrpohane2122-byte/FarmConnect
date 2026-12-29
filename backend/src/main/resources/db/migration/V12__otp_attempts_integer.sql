DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name = 'delivery_jobs'
          AND column_name = 'pickup_otp_attempts'
          AND data_type IN ('smallint', 'integer')
          AND is_nullable = 'NO'
    ) THEN
        RAISE EXCEPTION
            'pickup_otp_attempts is missing or is not a compatible non-null integer column';
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name = 'delivery_jobs'
          AND column_name = 'delivery_otp_attempts'
          AND data_type IN ('smallint', 'integer')
          AND is_nullable = 'NO'
    ) THEN
        RAISE EXCEPTION
            'delivery_otp_attempts is missing or is not a compatible non-null integer column';
    END IF;
END $$;
