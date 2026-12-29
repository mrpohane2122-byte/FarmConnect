CREATE OR REPLACE FUNCTION enforce_farm_gallery_limit()
RETURNS TRIGGER AS $$
DECLARE
    gallery_count INTEGER;
BEGIN
    IF NEW.image_type = 'FARM_GALLERY' THEN
        IF NEW.farm_id IS NULL THEN
            RAISE EXCEPTION 'FARM_GALLERY requires a farm_id';
        END IF;

        PERFORM id
        FROM farms
        WHERE id = NEW.farm_id
        FOR UPDATE;

        SELECT COUNT(*)
        INTO gallery_count
        FROM image_assets
        WHERE farm_id = NEW.farm_id
          AND image_type = 'FARM_GALLERY';

        IF gallery_count >= 10 THEN
            RAISE EXCEPTION 'A farm can have at most 10 gallery images'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER enforce_farm_gallery_limit_trigger
BEFORE INSERT ON image_assets
FOR EACH ROW
EXECUTE FUNCTION enforce_farm_gallery_limit();
